package dev.cadence.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.cadence.content.ContentCatalog;
import dev.cadence.content.QuizSession;
import dev.cadence.progress.ProgressService;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** The lesson player opens the steps after the onboarding check only once the check is passed at 83%: one mistake in six is allowed. */
@SpringBootTest
@AutoConfigureMockMvc
class QuizGateFlowTest {

    private static final String TOPIC = "module-00-foundations/topic-05-hello-world";

    @Autowired
    MockMvc mvc;

    @Autowired
    ProgressService progress;

    @Autowired
    ContentCatalog catalog;

    @DynamicPropertySource
    static void repository(DynamicPropertyRegistry registry) throws IOException {
        dev.cadence.TestRepository.register(registry, "quiz-gate");
    }

    @Test
    @DisplayName("4 of 6 (66%) leaves the check unpassed; 5 of 6 (83%) passes it")
    void theCheckAllowsOneMistake() throws Exception {
        var topic = catalog.topic(TOPIC).orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(83, topic.passPercent(), "every check passes at 83%, so one mistake in six is allowed");
        mvc.perform(get("/api/topics/" + TOPIC + "/progress")).andExpect(status().isOk())
                .andExpect(jsonPath("$.progress.quizPassed").value(false));

        progress.recordQuiz(topic, 1, result(4));
        mvc.perform(get("/api/topics/" + TOPIC + "/progress"))
                .andExpect(jsonPath("$.progress.quizBest").value(66))
                .andExpect(jsonPath("$.progress.quizPassed").value(false));

        progress.recordQuiz(topic, 2, result(5));
        mvc.perform(get("/api/topics/" + TOPIC + "/progress"))
                .andExpect(jsonPath("$.progress.quizBest").value(83))
                .andExpect(jsonPath("$.progress.quizPassed").value(true));
    }

    /** A graded check of six questions with {@code right} of them correct, scored the way QuizSession scores it. */
    private static QuizSession.Result result(int right) {
        var graded = new java.util.ArrayList<QuizSession.Graded>();
        for (int i = 0; i < 6; i++) {
            graded.add(new QuizSession.Graded("q" + i, "mcq", i < right, "x", "", "", ""));
        }
        int score = right * 100 / 6;
        return new QuizSession.Result(score, score >= 83, graded, right == 6 ? List.of() : List.of("concept"));
    }
}
