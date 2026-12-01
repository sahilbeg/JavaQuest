package dev.cadence.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class QuizHintTest {

    private static final Quiz QUIZ = new Quiz("m/t", 5, 83, List.of(
            new Quiz.Mcq("q1", "key-value", "Which is the key type?", List.of("String", "Integer", "Map", "int"), 0, null,
                    "The first type is the key.", "## Concept"),
            new Quiz.FillBlank("q2", "printing", "Print the word on its own line.", "System.out.___(\"hi\");",
                    List.of("println"), "println adds a new line.", "### Syntax: println"),
            new Quiz.PredictOutput("q3", "loops", null, "class Main {}", "1\n2\n3", "It counts to three.", "## Concept"),
            new Quiz.Order("q4", "steps", "Put the steps in order.", List.of("Write", "Compile", "Run"), "Write first.", "## Concept"),
            new Quiz.SpotTheBug("q5", "bugs", null, "a\nb\nc\nd\ne\nf", 4, "Line 4 is wrong.", "## Concept")));

    private static String hint(String id, int level, long seed) {
        return QuizSession.hint(QUIZ, seed, id, level).orElseThrow().text();
    }

    @Test
    @DisplayName("Level 1 names the idea and the KB part, and never the answer")
    void firstHintSaysWhereToLook() {
        assertEquals("This question tests key value. The part called \"Concept\" on the KB page explains it.", hint("q1", 1, 7),
                "the first hint points at the idea and the KB heading");
        assertFalse(hint("q2", 1, 7).contains("println"), "a KB heading that names the answer is not quoted");
    }

    @Test
    @DisplayName("Level 2 of a multiple-choice question leaves two choices and never rules out the answer")
    void mcqHintRulesOutWrongChoices() {
        for (long seed = 1; seed < 200; seed++) {
            String text = hint("q1", 2, seed);
            assertFalse(text.contains("\"String\""), "the right answer must never be ruled out (seed " + seed + "): " + text);
            assertEquals(2, text.split("\" or \"").length, "two of the three wrong choices go (seed " + seed + "): " + text);
        }
    }

    @Test
    @DisplayName("Level 2 narrows every other question type without giving the answer")
    void otherTypesNarrowDown() {
        assertEquals("The missing part is 7 characters long and starts with \"p\".", hint("q2", 2, 3), "a blank gets its length and first letter");
        assertEquals("The program prints 3 lines.", hint("q3", 2, 3), "an output question gets its line count");
        assertEquals("The first step is \"Write\".", hint("q4", 2, 3), "an order question gets its first step");
        for (long seed = 1; seed < 50; seed++) {
            String text = hint("q5", 2, seed);
            var numbers = text.replaceAll("[^0-9 ]", "").trim().split("\\s+");
            int from = Integer.parseInt(numbers[0]);
            int to = Integer.parseInt(numbers[1]);
            assertTrue(from <= 4 && 4 <= to && to - from == 2, "the window holds line 4 and spans three lines (seed " + seed + "): " + text);
        }
    }

    @Test
    @DisplayName("Each question has exactly two hints, and only for its own id")
    void twoHintsPerQuestion() {
        assertTrue(QuizSession.hint(QUIZ, 1, "q1", 2).orElseThrow().last(), "level 2 is the last hint");
        assertTrue(QuizSession.hint(QUIZ, 1, "q1", 3).isEmpty(), "there is no level 3");
        assertTrue(QuizSession.hint(QUIZ, 1, "nope", 1).isEmpty(), "an unknown question has no hint");
    }
}
