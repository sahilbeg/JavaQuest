package dev.cadence.hints;

import dev.cadence.content.PracticeFiles;
import dev.cadence.runner.TestRunResult;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The tasks of a coding ticket, read from its skeleton, and which of them the learner has finished.
 *
 * <p>A task is a numbered {@code TODO n: ...} comment in a skeleton file, in any course's language. Its owner is the
 * method or function it sits in (or, for a TODO above a declaration, the one right below it). A task is done when every
 * check that calls its owner passes in the latest run. A task whose owner no check calls counts as done only when the
 * whole run passes, so the helper never skips ahead on a guess.
 */
public final class CodeTasks {

    /**
     * One TODO in the skeleton. {@code owner} is the method or function it belongs to; when there is none (a TODO about a
     * field, a constant or an annotation), {@code symbol} is the name the checks would use instead: the field declared
     * right below it, or a method the TODO's own text names. Both can be null.
     */
    public record Task(int number, String text, String file, int line, String owner, String symbol) {

        /** How a check's code refers to this task, or null when nothing links them. */
        Pattern reference() {
            if (owner != null) {
                String name = Pattern.quote(owner);
                return Pattern.compile("(?<![\\w$])" + name + "\\s*\\(|<" + name + "[\\s/>]");
            }
            return symbol == null ? null : Pattern.compile("(?<![\\w$])" + Pattern.quote(symbol) + "(?![\\w$])");
        }
    }

    /** A check from the test files: its display name and the code inside it. */
    record Check(String name, String body) {}

    /** Where the learner stands: every task, and the first one still to do (null when all are done). */
    public record Status(List<Task> tasks, Task current, List<TestRunResult.TestCaseResult> currentFailures,
                         boolean compiles, boolean ran) {
        public int done() {
            return current == null ? tasks.size() : tasks.indexOf(current);
        }
    }

    private static final Pattern TODO = Pattern.compile("(?://|#|/\\*+|<!--|\\{/\\*)\\s*TODO\\s+(\\d+)\\s*:\\s*(.*?)\\s*(?:\\*/\\}?|-->)?\\s*$");
    private static final Set<String> NOT_NAMES = Set.of("if", "for", "while", "switch", "catch", "return", "new", "else",
            "do", "try", "synchronized", "function", "constructor", "super", "this", "throw", "assert", "case");
    private static final Pattern JAVA_METHOD = Pattern.compile("^\\s*(?:@\\w+\\s+)*(?:(?:public|private|protected|static|final|abstract|default|synchronized)\\s+)*(?:<[^>]+>\\s+)?[\\w<>\\[\\],.?\\s]+?\\s+(\\w+)\\s*\\([^;]*$");
    private static final Pattern JS_FUNCTION = Pattern.compile("(?:^|\\s)function\\s*\\*?\\s*(\\w+)\\s*\\(");
    private static final Pattern JS_ARROW = Pattern.compile("(?:^|\\s)(?:const|let|var)\\s+(\\w+)\\s*(?::[^=]+)?=\\s*(?:async\\s*)?(?:\\([^)]*\\)|\\w+)\\s*(?::[^=]+)?=>");
    private static final Pattern JS_METHOD = Pattern.compile("^\\s*(?:(?:public|private|protected|static|async|get|set)\\s+)*(\\w+)\\s*\\([^)]*\\)\\s*(?::[^{]+)?\\{\\s*$");
    private static final Pattern FIELD = Pattern.compile("^(?:export\\s+)?(?:(?:public|private|protected|static|final|readonly|const|let|var)\\s+)*(?:[\\w<>\\[\\],.?]+\\s+)?(\\w+)\\s*(?::[^=;]+)?(?:=|;)");
    private static final Pattern NAMED_CALL = Pattern.compile("(?<![\\w.$])(\\w+)\\(\\)");
    private static final Pattern JUNIT_NAME = Pattern.compile("@DisplayName\\(\\s*\"((?:[^\"\\\\]|\\\\.)*)\"\\s*\\)");
    private static final Pattern VITEST_NAME = Pattern.compile("(?<![\\w.])(?:it|test)(?:\\.\\w+)?\\s*\\(\\s*([\"'`])((?:(?!\\1)[^\\\\]|\\\\.)*)\\1");

    private CodeTasks() {}

    /** Every TODO in the skeleton, ordered by its number, then by file. */
    public static List<Task> read(Path skeleton) {
        var tasks = new ArrayList<Task>();
        for (Path file : sourceFiles(skeleton)) {
            List<String> lines = lines(file);
            for (int i = 0; i < lines.size(); i++) {
                Matcher m = TODO.matcher(lines.get(i));
                if (m.find()) {
                    String owner = owner(lines, i);
                    String text = m.group(2).strip();
                    tasks.add(new Task(Integer.parseInt(m.group(1)), text,
                            skeleton.relativize(file).toString().replace('\\', '/'), i + 1, owner,
                            owner == null ? symbol(lines, i, text) : null));
                }
            }
        }
        tasks.sort(Comparator.comparingInt(Task::number).thenComparing(Task::file).thenComparingInt(Task::line));
        return List.copyOf(tasks);
    }

    /** The method or function a TODO belongs to: the one declared right below it, or else the one it sits inside. */
    static String owner(List<String> lines, int todo) {
        for (int i = todo + 1; i < lines.size() && i <= todo + 8; i++) {
            String code = lines.get(i).strip();
            if (code.isEmpty() || code.startsWith("//") || code.startsWith("*") || code.startsWith("/*") || code.startsWith("@")) {
                continue;
            }
            String name = declared(lines.get(i));
            if (name != null) {
                return name;
            }
            break;
        }
        int depth = indent(lines.get(todo));
        for (int i = todo - 1; i >= 0; i--) {
            String line = lines.get(i);
            if (line.isBlank() || indent(line) >= depth) {
                continue;
            }
            String name = declared(line);
            if (name != null) {
                return name;
            }
            depth = indent(line);
        }
        return null;
    }

    /** For a TODO with no owner: the field or constant declared right below it, or a method its text names. */
    static String symbol(List<String> lines, int todo, String text) {
        for (int i = todo + 1; i < lines.size() && i <= todo + 6; i++) {
            String code = lines.get(i).strip();
            if (code.isEmpty() || code.startsWith("//") || code.startsWith("*") || code.startsWith("/*") || code.startsWith("@")) {
                continue;
            }
            Matcher field = FIELD.matcher(code);
            if (field.find() && !NOT_NAMES.contains(field.group(1))) {
                return field.group(1);
            }
            break;
        }
        Matcher named = NAMED_CALL.matcher(text);
        while (named.find()) {
            if (!NOT_NAMES.contains(named.group(1))) {
                return named.group(1);
            }
        }
        return null;
    }

    private static String declared(String line) {
        String code = line.replaceFirst("//.*$", "");
        for (Pattern p : List.of(JS_FUNCTION, JS_ARROW, JS_METHOD, JAVA_METHOD)) {
            Matcher m = p.matcher(code);
            if (m.find() && !NOT_NAMES.contains(m.group(1))) {
                return m.group(1);
            }
        }
        return null;
    }

    private static int indent(String line) {
        int n = 0;
        while (n < line.length() && Character.isWhitespace(line.charAt(n))) {
            n++;
        }
        return n;
    }

    /** Each check in the test files, by the name the runner reports: JUnit's @DisplayName, or Vitest's it/test title. */
    static List<Check> checks(Path tests) {
        var found = new ArrayList<Check>();
        for (Path file : sourceFiles(tests)) {
            String text = String.join("\n", lines(file));
            boolean junit = file.toString().endsWith(".java");
            Matcher m = (junit ? JUNIT_NAME : VITEST_NAME).matcher(text);
            while (m.find()) {
                String name = unescape(junit ? m.group(1) : m.group(2));
                int open = text.indexOf('{', m.end());
                if (open >= 0) {
                    found.add(new Check(name, block(text, open)));
                }
            }
        }
        return found;
    }

    /** The text from an opening brace to its matching closing brace, skipping braces inside strings. */
    static String block(String text, int open) {
        int depth = 0;
        char quote = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'' || c == '`') {
                quote = c;
            } else if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return text.substring(open, i + 1);
            }
        }
        return text.substring(open);
    }

    /** Works out which tasks are done from the latest run. With no run yet, or code that doesn't compile, none are. */
    public static Status status(List<Task> tasks, Path tests, TestRunResult latest) {
        boolean ran = latest != null;
        boolean compiles = !ran || latest.compileErrors().isEmpty();
        if (!ran || !compiles || latest.tests().isEmpty()) {
            Task first = tasks.isEmpty() ? null : tasks.getFirst();
            return new Status(tasks, first, List.of(), compiles, ran && compiles && !latest.tests().isEmpty());
        }
        boolean allPass = latest.tests().stream().allMatch(TestRunResult.TestCaseResult::passed);
        Map<String, TestRunResult.TestCaseResult> results = new LinkedHashMap<>();
        latest.tests().forEach(t -> results.putIfAbsent(t.name(), t));
        List<Check> checks = checks(tests);
        // A task no check refers to (a field, a helper, an HTTP route) counts as done once everything passes, or once a
        // later task that checks do refer to is done: tickets are written so their tasks build on each other in order.
        var related = tasks.stream().map(t -> related(t, checks, results)).toList();
        var linkedDone = new boolean[tasks.size()];
        for (int i = 0; i < tasks.size(); i++) {
            linkedDone[i] = !related.get(i).isEmpty() && related.get(i).stream().allMatch(TestRunResult.TestCaseResult::passed);
        }
        for (int i = 0; i < tasks.size(); i++) {
            Task task = tasks.get(i);
            boolean done = linkedDone[i] || (related.get(i).isEmpty() && (allPass || laterDone(linkedDone, i)));
            if (!done) {
                var mine = related.get(i);
                var failing = mine.stream().filter(t -> !t.passed()).toList();
                if (failing.isEmpty() && !allPass) {
                    failing = latest.tests().stream().filter(t -> !t.passed()).limit(1).toList();
                }
                return new Status(tasks, task, failing, true, true);
            }
        }
        return new Status(tasks, null, latest.tests().stream().filter(t -> !t.passed()).toList(), true, true);
    }

    private static boolean laterDone(boolean[] linkedDone, int index) {
        for (int j = index + 1; j < linkedDone.length; j++) {
            if (linkedDone[j]) {
                return true;
            }
        }
        return false;
    }

    private static List<TestRunResult.TestCaseResult> related(Task task, List<Check> checks,
                                                              Map<String, TestRunResult.TestCaseResult> results) {
        Pattern call = task.reference();
        if (call == null) {
            return List.of();
        }
        return checks.stream()
                .filter(c -> call.matcher(c.body()).find())
                .map(c -> results.get(c.name()))
                .filter(r -> r != null)
                .distinct()
                .toList();
    }

    private static List<Path> sourceFiles(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> files = Files.walk(root)) {
            return files.filter(PracticeFiles::isSource).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> lines(Path file) {
        try {
            return Files.readAllLines(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String unescape(String s) {
        return s.replace("\\\"", "\"").replace("\\'", "'").replace("\\`", "`").replace("\\\\", "\\");
    }
}
