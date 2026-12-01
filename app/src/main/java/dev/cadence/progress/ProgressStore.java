package dev.cadence.progress;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class ProgressStore {

    public record Row(String topicId, int quizBest, int quizAttempts, boolean testsPassed, int failedRuns,
                      int hintsUsed, int failedRunsAtLastHint, boolean solutionViewed, Instant masteredAt) {

        static Row empty(String topicId) {
            return new Row(topicId, 0, 0, false, 0, 0, 0, false, null);
        }
    }

    private final JdbcClient jdbc;

    public ProgressStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Row row(String topicId) {
        return jdbc.sql("""
                        SELECT topic_id, quiz_best, quiz_attempts, tests_passed, failed_runs, hints_used,
                               failed_runs_at_last_hint, solution_viewed, mastered_at
                        FROM topic_progress WHERE topic_id = ?""")
                .param(topicId)
                .query((rs, n) -> new Row(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getBoolean(4), rs.getInt(5),
                        rs.getInt(6), rs.getInt(7), rs.getBoolean(8),
                        Optional.ofNullable(rs.getObject(9, OffsetDateTime.class)).map(OffsetDateTime::toInstant).orElse(null)))
                .optional()
                .orElse(Row.empty(topicId));
    }

    public void save(Row row, Instant now) {
        jdbc.sql("""
                        MERGE INTO topic_progress (topic_id, quiz_best, quiz_attempts, tests_passed, failed_runs, hints_used,
                                                   failed_runs_at_last_hint, solution_viewed, mastered_at, last_seen)
                        KEY (topic_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(row.topicId(), row.quizBest(), row.quizAttempts(), row.testsPassed(), row.failedRuns(),
                        row.hintsUsed(), row.failedRunsAtLastHint(), row.solutionViewed(),
                        row.masteredAt() == null ? null : row.masteredAt().atOffset(ZoneOffset.UTC), now.atOffset(ZoneOffset.UTC))
                .update();
    }

    /** One hint from the helper's log: which task it was for (0 for the whole ticket), its level and its text. */
    public record LoggedHint(int task, int level, String text) {}

    public void logHint(String topicId, int task, int level, String text, Instant now) {
        jdbc.sql("INSERT INTO hint_log (topic_id, task, level, text, created_at) VALUES (?, ?, ?, ?, ?)")
                .params(topicId, task, level, text, now.atOffset(ZoneOffset.UTC))
                .update();
    }

    public List<LoggedHint> hintLog(String topicId) {
        return jdbc.sql("SELECT task, level, text FROM hint_log WHERE topic_id = ? ORDER BY id")
                .param(topicId)
                .query((rs, n) -> new LoggedHint(rs.getInt(1), rs.getInt(2), rs.getString(3)))
                .list();
    }

    /** Task hints (the "where" and "what the check expects" levels), which hints_used does not count. */
    public int taskHintCount(String topicId) {
        return jdbc.sql("SELECT COUNT(*) FROM hint_log WHERE topic_id = ? AND level < 3").param(topicId).query(Integer.class).single();
    }

    public void addTestRun(String topicId, String source, String outcome, int passed, int total, long durationMs,
                           String resultJson, Instant now) {
        jdbc.sql("""
                        INSERT INTO test_run (topic_id, source, outcome, passed, total, duration_ms, result_json, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(topicId, source, outcome, passed, total, durationMs, resultJson, now.atOffset(ZoneOffset.UTC))
                .update();
    }

    public Optional<String> latestRunJson(String topicId) {
        return jdbc.sql("SELECT result_json FROM test_run WHERE topic_id = ? ORDER BY id DESC LIMIT 1")
                .param(topicId)
                .query(String.class)
                .optional();
    }

    /** {@code correct} and {@code answered} are null when the result carries no graded questions. */
    public void addQuizAttempt(String topicId, long seed, int score, boolean passed, List<String> weakConcepts,
                               Integer correct, Integer answered, Instant now) {
        jdbc.sql("""
                        INSERT INTO quiz_attempt (topic_id, seed, score, passed, weak_concepts, correct, answered, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?)""")
                .params(topicId, seed, score, passed, String.join(",", weakConcepts), correct, answered,
                        now.atOffset(ZoneOffset.UTC))
                .update();
    }

    /** One onboarding check as the grade panel needs it. Counts are null for checks taken before they were stored. */
    public record QuizAnswers(String topicId, int score, Integer correct, Integer answered) {}

    /** Every onboarding check ever graded, oldest first. Read-only. */
    public List<QuizAnswers> quizAnswers() {
        return jdbc.sql("SELECT topic_id, score, correct, answered FROM quiz_attempt ORDER BY id")
                .query((rs, n) -> new QuizAnswers(rs.getString(1), rs.getInt(2),
                        rs.getObject(3, Integer.class), rs.getObject(4, Integer.class)))
                .list();
    }

    /** How many tickets were first completed at or after {@code from} and before {@code to}. */
    public int masteredBetween(Instant from, Instant to) {
        return jdbc.sql("SELECT COUNT(*) FROM topic_progress WHERE mastered_at >= ? AND mastered_at < ?")
                .params(from.atOffset(ZoneOffset.UTC), to.atOffset(ZoneOffset.UTC))
                .query(Integer.class)
                .single();
    }

    public StudySettings settings() {
        return jdbc.sql("SELECT daily_limit_on, daily_limit FROM player WHERE id = 1")
                .query((rs, n) -> new StudySettings(rs.getBoolean(1), rs.getInt(2)))
                .single();
    }

    /** A position with the id of its ticket and when it was saved. */
    public record SavedPosition(String topicId, LessonPosition position, Instant savedAt) {}

    public Optional<LessonPosition> position(String topicId) {
        return jdbc.sql("SELECT step, furthest, total, label FROM lesson_position WHERE topic_id = ?")
                .param(topicId)
                .query((rs, n) -> new LessonPosition(rs.getInt(1), rs.getInt(2), rs.getInt(3), rs.getString(4)))
                .optional();
    }

    public void savePosition(String topicId, LessonPosition position, Instant now) {
        jdbc.sql("""
                        MERGE INTO lesson_position (topic_id, step, furthest, total, label, updated_at)
                        KEY (topic_id) VALUES (?, ?, ?, ?, ?, ?)""")
                .params(topicId, position.step(), position.furthest(), position.total(), position.label(),
                        now.atOffset(ZoneOffset.UTC))
                .update();
    }

    /** Every saved position, the most recent first. */
    public List<SavedPosition> positions() {
        return jdbc.sql("SELECT topic_id, step, furthest, total, label, updated_at FROM lesson_position ORDER BY updated_at DESC")
                .query((rs, n) -> new SavedPosition(rs.getString(1),
                        new LessonPosition(rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getString(5)),
                        rs.getObject(6, OffsetDateTime.class).toInstant()))
                .list();
    }

    public VoiceSettings voice() {
        return jdbc.sql("SELECT voice_name, voice_rate FROM player WHERE id = 1")
                .query((rs, n) -> new VoiceSettings(rs.getString(1), rs.getDouble(2)))
                .single();
    }

    public void saveVoice(VoiceSettings voice) {
        jdbc.sql("UPDATE player SET voice_name = ?, voice_rate = ? WHERE id = 1")
                .params(voice.name(), voice.rate())
                .update();
    }

    public void saveSettings(StudySettings settings) {
        jdbc.sql("UPDATE player SET daily_limit_on = ?, daily_limit = ? WHERE id = 1")
                .params(settings.dailyLimitOn(), settings.dailyLimit())
                .update();
    }
}
