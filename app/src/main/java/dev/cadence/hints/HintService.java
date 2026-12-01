package dev.cadence.hints;

import dev.cadence.content.Topic;
import dev.cadence.practice.CompilerHelp;
import dev.cadence.practice.PracticeResult;
import dev.cadence.progress.ProgressService;
import dev.cadence.progress.ProgressStore;
import dev.cadence.runner.TestRunResult;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The helper's coding hints, task by task. Each press of the hint button looks at the learner's latest run, finds the
 * first task (TODO) that isn't done yet, and gives the next hint for that task:
 *
 * <ol>
 *   <li>where the task is and what it asks (the TODO line, its file and its method),</li>
 *   <li>what the red check for that task expects (its name and message),</li>
 *   <li>then the ticket's general hints from meta.yaml, one per press, while any are left.</li>
 * </ol>
 *
 * <p>So a ticket with N tasks offers up to 2 × N task hints plus its general hints. A press that has nothing new to
 * give (no checks run yet, or every hint already open) answers with a nudge and is not counted. A ticket with no TODO
 * lines (or no code) gets its general hints straight away.
 */
@Service
public class HintService {

    public static final int WHERE = 1;
    public static final int EXPECTS = 2;
    public static final int GENERAL = 3;

    /** One answer to the hint button. {@code counted} is false for a nudge that opened nothing new. */
    public record CodeHint(String text, boolean counted, int task, int taskCount, int level) {}

    private final ProgressService progress;
    private final ProgressStore store;
    private final Clock clock;

    public HintService(ProgressService progress, ProgressStore store, Clock clock) {
        this.progress = progress;
        this.store = store;
        this.clock = clock;
    }

    /** Every hint the learner has opened for this ticket, oldest first, for replaying in the chat. */
    public List<String> opened(Topic topic) {
        var log = store.hintLog(topic.id());
        var general = progress.openedGeneralHints(topic);
        long loggedGeneral = log.stream().filter(h -> h.level() == GENERAL).count();
        var texts = new ArrayList<String>();
        // General hints opened before the log existed come first, in the order they were opened.
        texts.addAll(general.subList(0, (int) Math.max(0, general.size() - loggedGeneral)));
        log.forEach(h -> texts.add(h.text()));
        return texts;
    }

    @Transactional
    public CodeHint next(Topic topic) {
        List<CodeTasks.Task> tasks = topic.practiceDir() != null ? CodeTasks.read(topic.practiceSkeleton()) : List.of();
        if (tasks.isEmpty()) {
            return general(topic, 0, 0);
        }
        TestRunResult latest = progress.latestRun(topic.id()).map(PracticeResult::result).orElse(null);
        CodeTasks.Status status = CodeTasks.status(tasks, topic.practiceTests(), latest);
        if (!status.compiles()) {
            var error = latest.compileErrors().getFirst();
            String plain = CompilerHelp.explainAll(List.of(error)).stream().findFirst().filter(s -> !s.isBlank()).orElse(error.message().lines().findFirst().orElse(""));
            return nudge("Your code doesn't compile yet, so no check can run. Fix this first: " + error.file()
                    + ", line " + error.line() + ". " + plain, 0, tasks.size());
        }
        CodeTasks.Task task = status.current();
        if (task == null) {
            if (status.currentFailures().isEmpty()) {
                return nudge("Every task is done and every check passes. Nice work!", 0, tasks.size());
            }
            return general(topic, 0, tasks.size());
        }
        int number = task.number();
        var shown = store.hintLog(topic.id()).stream().filter(h -> h.task() == number).map(ProgressStore.LoggedHint::level).toList();
        if (!shown.contains(WHERE)) {
            String where = task.owner() == null ? task.file() : task.owner() + "() in " + task.file();
            return log(topic, number, tasks.size(), WHERE, "Task " + position(tasks, task) + " of " + tasks.size()
                    + (status.done() > 0 ? " (you've finished " + status.done() + ")" : "") + ": " + sentence(task.text())
                    + " It's TODO " + number + ", in " + where + ".");
        }
        if (!shown.contains(EXPECTS)) {
            if (!status.ran() || status.currentFailures().isEmpty()) {
                return nudge("Run the checks once, then ask again. I'll tell you exactly what the check for task "
                        + position(tasks, task) + " expects.", number, tasks.size());
            }
            var failing = status.currentFailures().getFirst();
            return log(topic, number, tasks.size(), EXPECTS, "For task " + position(tasks, task) + ", the check \""
                    + failing.name() + "\" is red. It says: " + note(failing.message())
                    + " The Checks panel shows your output next to the expected one.");
        }
        return general(topic, number, tasks.size());
    }

    private CodeHint general(Topic topic, int task, int taskCount) {
        Optional<String> hint = progress.openNextGeneralHint(topic);
        if (hint.isPresent()) {
            store.logHint(topic.id(), task, GENERAL, hint.get(), clock.instant());
            return new CodeHint(hint.get(), true, task, taskCount, GENERAL);
        }
        return nudge(task == 0 && taskCount == 0
                ? "That's every hint I have for this ticket. Read the KB page once more, then have another go."
                : "That's every hint I have for this task. Read its TODO line again, change one thing, and run the checks."
                        + " After one more try, the solution opens if you still need it.", task, taskCount);
    }

    private CodeHint log(Topic topic, int task, int taskCount, int level, String text) {
        store.logHint(topic.id(), task, level, text, clock.instant());
        return new CodeHint(text, true, task, taskCount, level);
    }

    private static CodeHint nudge(String text, int task, int taskCount) {
        return new CodeHint(text, false, task, taskCount, 0);
    }

    private static int position(List<CodeTasks.Task> tasks, CodeTasks.Task task) {
        return tasks.indexOf(task) + 1;
    }

    private static String sentence(String text) {
        String t = text.strip();
        String first = t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
        return first.endsWith(".") || first.endsWith("!") || first.endsWith("?") ? first : first + ".";
    }

    /** The learner's part of a check message: JUnit's text before "==>", or a Vitest message's first line. */
    static String note(String message) {
        if (message == null || message.isBlank()) {
            return "it fails, but has no message.";
        }
        String text = message.contains(" ==> ") ? message.substring(0, message.indexOf(" ==> ")) : message.lines().findFirst().orElse(message);
        text = text.strip();
        if (text.length() > 300) {
            text = text.substring(0, 300) + "…";
        }
        return text.endsWith(".") ? text : text + ".";
    }
}
