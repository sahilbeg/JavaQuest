package dev.cadence.progress;

/** The progress rules from docs/GAMIFICATION.md, kept free of storage so each one is tested directly. */
public final class ProgressRules {

    private ProgressRules() {}

    public static boolean solutionAvailable(boolean testsPassed, int hintsUsed, int hintCount,
                                            int failedRuns, int failedRunsAtLastHint) {
        return testsPassed || (hintsUsed >= hintCount && failedRuns > failedRunsAtLastHint);
    }

    public static boolean mastered(int quizBest, int passPercent, boolean testsPassed, boolean codeTopic, boolean hasQuiz) {
        if (!hasQuiz) {
            return testsPassed;
        }
        return quizBest >= passPercent && (testsPassed || !codeTopic);
    }

    public static int masteryPercent(int quizBest, int passPercent, boolean testsPassed, boolean codeTopic, boolean hasQuiz) {
        if (!hasQuiz) {
            return testsPassed ? 100 : 0;
        }
        int quizPart = Math.min(100, quizBest * 100 / passPercent);
        if (!codeTopic) {
            return quizPart;
        }
        return quizPart / 2 + (testsPassed ? 50 : 0);
    }
}
