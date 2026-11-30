package dev.cadence.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.cadence.content.ContentCatalog;
import dev.cadence.content.QuizSession;
import dev.cadence.progress.ProgressService;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.util.List;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** The all-time grade panel, from an empty database to old and new onboarding checks across two courses. */
@SpringBootTest
@AutoConfigureMockMvc
class GradesFlowTest {

    private static final String JAVA_TOPIC = "module-00-foundations/topic-05-hello-world";
    private static final String WEB_TOPIC = "web-01-html/topic-01-elements-and-tags";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ProgressService progress;

    @Autowired
    ContentCatalog catalog;

    @DynamicPropertySource
    static void repository(DynamicPropertyRegistry registry) throws IOException {
        dev.cadence.TestRepository.register(registry, "grades-flow");
    }

    @Test
    @DisplayName("Grades count old checks from their score and new checks from their stored answers")
    void gradesCombineOldAndNewChecks() throws Exception {
        mvc.perform(get("/api/grades")).andExpect(status().isOk())
                .andExpect(jsonPath("$.overall.answered").value(0))
                .andExpect(jsonPath("$.overall.percent").value(Matchers.nullValue()))
                .andExpect(jsonPath("$.message").value(Matchers.startsWith("Take your first")))
                .andExpect(jsonPath("$.courses.length()").value(0));

        // A check taken before answer counts were stored: only its score (5 of 6 right) is on the row.
        jdbc.sql("INSERT INTO quiz_attempt (topic_id, seed, score, passed, weak_concepts, created_at) VALUES (?, 7, 83, TRUE, '', ?)")
                .params(JAVA_TOPIC, OffsetDateTime.now()).update();

        // A real check through the API with no answers: 0 of 6 right, stored with its counts.
        String quiz = mvc.perform(get("/api/topics/" + JAVA_TOPIC + "/quiz")).andReturn().getResponse().getContentAsString();
        long seed = ((Number) JsonPath.read(quiz, "$.seed")).longValue();
        mvc.perform(post("/api/topics/" + JAVA_TOPIC + "/quiz").header(LocalOnlyFilter.WRITE_HEADER, "1")
                .contentType("application/json").content("{\"seed\":" + seed + ",\"answers\":{}}"))
                .andExpect(status().isOk());

        // A web check with 2 of 3 right. Its module is on every frontend course's path.
        var graded = List.of(
                new QuizSession.Graded("a", "mcq", true, "x", "", "", ""),
                new QuizSession.Graded("b", "mcq", true, "y", "", "", ""),
                new QuizSession.Graded("c", "mcq", false, "z", "", "", ""));
        progress.recordQuiz(catalog.topic(WEB_TOPIC).orElseThrow(), 3, new QuizSession.Result(66, false, graded, List.of("z")));

        mvc.perform(get("/api/grades")).andExpect(status().isOk())
                .andExpect(jsonPath("$.overall.correct").value(7))
                .andExpect(jsonPath("$.overall.answered").value(15))
                .andExpect(jsonPath("$.overall.percent").value(46))
                .andExpect(jsonPath("$.checks").value(3))
                .andExpect(jsonPath("$.estimatedChecks").value(1))
                .andExpect(jsonPath("$.message").value(Matchers.startsWith("Every wrong answer")))
                .andExpect(jsonPath("$.courses[?(@.id == 'java-swe')].grade.correct").value(Matchers.contains(5)))
                .andExpect(jsonPath("$.courses[?(@.id == 'java-swe')].grade.answered").value(Matchers.contains(12)))
                .andExpect(jsonPath("$.courses[?(@.id == 'java-swe')].modules[0].id").value(Matchers.contains("module-00-foundations")))
                .andExpect(jsonPath("$.courses[?(@.id == 'java-swe')].modules[0].topics[0].key").value(Matchers.contains("SPK-0005")))
                .andExpect(jsonPath("$.courses[?(@.id == 'java-swe')].modules[0].topics[0].checks").value(Matchers.contains(2)))
                .andExpect(jsonPath("$.courses[?(@.id == 'java-swe')].modules[0].topics[0].grade.percent").value(Matchers.contains(41)))
                .andExpect(jsonPath("$.courses[?(@.id == 'frontend-vanilla')].modules[0].topics[0].key").value(Matchers.contains("WEB-0101")))
                .andExpect(jsonPath("$.courses[?(@.id == 'frontend-vanilla')].grade.percent").value(Matchers.contains(66)))
                .andExpect(jsonPath("$.courses[?(@.id == 'frontend-react')].grade.answered").value(Matchers.contains(3)));

        // Reading grades never writes: the old row keeps its empty counts.
        var answered = jdbc.sql("SELECT answered FROM quiz_attempt WHERE seed = 7").query((rs, n) -> rs.getObject(1)).list();
        org.junit.jupiter.api.Assertions.assertEquals(1, answered.size(), "the old check's row must still be there");
        org.junit.jupiter.api.Assertions.assertNull(answered.getFirst(), "an old check's row must stay as it was");
    }
}
