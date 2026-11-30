package dev.cadence.grades;

import dev.cadence.content.ContentCatalog;
import dev.cadence.content.CourseLibrary;
import dev.cadence.content.Topic;
import dev.cadence.course.Courses;
import dev.cadence.progress.ProgressStore;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * The learner's all-time grade on onboarding checks: right answers out of every answer, overall and per ticket.
 *
 * <p>Checks graded since migration V7 store exactly how many questions they asked and how many were right. Older
 * checks stored only the score, {@code floor(correct * 100 / asked)}. For those, {@code asked} is the quiz's draw count
 * (6 for every quiz so far), and {@code correct} is the one count that gives that score. With at most 100 questions
 * that count is unique, so the old grades are exact as long as the quiz's draw count has not changed since.
 * Spaced-repetition reviews are not stored per attempt, so they are not counted.
 */
@Service
public class QuizGrades {

    /** {@code percent} is null when nothing was answered. It rounds down, so 100% means every answer was right. */
    public record Grade(int correct, int answered, Integer percent) {
        static final Grade NONE = new Grade(0, 0, null);

        static Grade of(int correct, int answered) {
            return new Grade(correct, answered, answered == 0 ? null : correct * 100 / answered);
        }

        Grade plus(Grade other) {
            return of(correct + other.correct, answered + other.answered);
        }
    }

    public record TopicGrade(String id, String key, String title, int checks, Grade grade) {}

    public record ModuleGrade(String id, String title, Grade grade, List<TopicGrade> topics) {}

    public record CourseGrade(String id, String title, boolean active, Grade grade, List<ModuleGrade> modules) {}

    /**
     * {@code checks} is every graded check counted; {@code estimatedChecks} is how many of them were worked out from
     * their score because they were taken before answer counts were stored.
     */
    public record Report(Grade overall, String message, int checks, int estimatedChecks, List<CourseGrade> courses) {}

    private final ProgressStore store;
    private final CourseLibrary library;
    private final Courses courses;

    public QuizGrades(ProgressStore store, Courses courses) {
        this.store = store;
        this.courses = courses;
        this.library = courses.library();
    }

    public Report report() {
        ContentCatalog everything = library.library();
        Map<String, Grade> byTopic = new HashMap<>();
        Map<String, Integer> checksByTopic = new HashMap<>();
        Grade overall = Grade.NONE;
        int checks = 0;
        int estimated = 0;
        for (var row : store.quizAnswers()) {
            Optional<Grade> grade = row.answered() != null && row.correct() != null
                    ? Optional.of(Grade.of(row.correct(), row.answered()))
                    : estimate(row.score(), everything.topic(row.topicId()));
            if (grade.isEmpty()) {
                continue;
            }
            if (row.answered() == null) {
                estimated++;
            }
            checks++;
            overall = overall.plus(grade.get());
            byTopic.merge(row.topicId(), grade.get(), Grade::plus);
            checksByTopic.merge(row.topicId(), 1, Integer::sum);
        }
        String active = courses.activeId();
        var courseGrades = new ArrayList<CourseGrade>();
        for (var course : library.courses()) {
            ContentCatalog catalog = library.catalog(course.id());
            var modules = new ArrayList<ModuleGrade>();
            Grade courseGrade = Grade.NONE;
            for (var module : catalog.modules()) {
                var topics = new ArrayList<TopicGrade>();
                Grade moduleGrade = Grade.NONE;
                for (Topic topic : catalog.topics()) {
                    Grade grade = byTopic.get(topic.id());
                    if (grade == null || !topic.meta().moduleId().equals(module.id())) {
                        continue;
                    }
                    topics.add(new TopicGrade(topic.id(), topic.meta().ticket().key(), topic.meta().ticket().title(),
                            checksByTopic.get(topic.id()), grade));
                    moduleGrade = moduleGrade.plus(grade);
                }
                if (!topics.isEmpty()) {
                    modules.add(new ModuleGrade(module.id(), module.title(), moduleGrade, topics));
                    courseGrade = courseGrade.plus(moduleGrade);
                }
            }
            if (!modules.isEmpty()) {
                courseGrades.add(new CourseGrade(course.id(), course.title(), course.id().equals(active), courseGrade, modules));
            }
        }
        return new Report(overall, encouragement(overall), checks, estimated, courseGrades);
    }

    /** A check from before answer counts were stored: its draw count and the right answers that give its score. */
    private static Optional<Grade> estimate(int score, Optional<Topic> topic) {
        return topic.filter(Topic::hasQuiz).map(t -> {
            int asked = t.quiz().drawCount();
            return Grade.of(correctFromScore(score, asked), asked);
        });
    }

    /** The number of right answers out of {@code asked} that scores {@code score}, as the quiz grader rounds it. */
    static int correctFromScore(int score, int asked) {
        for (int correct = 0; correct <= asked; correct++) {
            if (correct * 100 / asked == score) {
                return correct;
            }
        }
        return Math.clamp(Math.round(score * asked / 100.0), 0, asked);
    }

    /** A short line for the learner, based on the overall grade. Written for a 15-year-old, every sentence short. */
    static String encouragement(Grade overall) {
        if (overall.percent() == null) {
            return "Take your first onboarding check, and your grade shows up here.";
        }
        int percent = overall.percent();
        if (percent >= 90) {
            return "Outstanding! You get almost every question right. Keep that sharp eye.";
        }
        if (percent >= 75) {
            return "Great work! Most of your answers are right. Keep the streak going.";
        }
        if (percent >= 60) {
            return "Good going! Every check you take makes the ideas stick a little more.";
        }
        return "Every wrong answer shows you what to read again. Keep at it, and it gets easier.";
    }
}
