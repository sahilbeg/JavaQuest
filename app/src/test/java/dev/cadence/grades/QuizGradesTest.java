package dev.cadence.grades;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class QuizGradesTest {

    @Test
    @DisplayName("An old check's score gives back exactly how many answers were right")
    void scoreRoundTripsToTheRightCount() {
        for (int asked = 1; asked <= 100; asked++) {
            for (int correct = 0; correct <= asked; correct++) {
                int score = correct * 100 / asked;
                assertEquals(correct, QuizGrades.correctFromScore(score, asked),
                        correct + " of " + asked + " scores " + score + " and must map back to " + correct);
            }
        }
    }

    @Test
    @DisplayName("A score no draw size can give falls back to the nearest count")
    void impossibleScoreFallsBackToTheNearestCount() {
        assertEquals(3, QuizGrades.correctFromScore(51, 6), "51% of 6 questions is nearest to 3 right");
    }

    @Test
    @DisplayName("Every encouragement line keeps its sentences under 25 words")
    void encouragementIsShort() {
        for (var grade : new QuizGrades.Grade[] {QuizGrades.Grade.NONE, QuizGrades.Grade.of(0, 6),
                QuizGrades.Grade.of(4, 6), QuizGrades.Grade.of(5, 6), QuizGrades.Grade.of(6, 6)}) {
            String line = QuizGrades.encouragement(grade);
            for (String sentence : line.split("[.!?]")) {
                assertTrue(sentence.isBlank() || sentence.strip().split("\\s+").length < 25, "Too long: " + sentence);
            }
        }
    }

    @Test
    @DisplayName("The percent rounds down, so only a perfect record shows 100%")
    void percentRoundsDown() {
        assertEquals(99, QuizGrades.Grade.of(199, 200).percent(), "199 of 200 must not show as 100%");
        assertEquals(84, QuizGrades.Grade.of(211, 251).percent(), "211 of 251 is 84%");
        assertEquals(null, QuizGrades.Grade.of(0, 0).percent(), "no answers means no percent");
    }
}
