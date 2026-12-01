package dev.cadence.career;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import dev.cadence.web.LocalOnlyFilter;
import java.io.IOException;
import java.sql.Date;
import java.time.LocalDate;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** Two reviews due today: answering one moves it from "due" to "done today", so the page can say "Review 2 of 2". */
@SpringBootTest
@AutoConfigureMockMvc
class ReviewProgressFlowTest {

    private static final String FIRST = "module-01-basics/topic-01-variables";
    private static final String SECOND = "module-01-basics/topic-02-primitive-types";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @DynamicPropertySource
    static void repository(DynamicPropertyRegistry registry) throws IOException {
        dev.cadence.TestRepository.register(registry, "review-progress");
    }

    @Test
    @DisplayName("Answering a due review counts it as done today and leaves the rest due")
    void answeringAReviewCountsItAsDoneToday() throws Exception {
        Date yesterday = Date.valueOf(LocalDate.now().minusDays(1));
        for (String topic : new String[] {FIRST, SECOND}) {
            jdbc.sql("INSERT INTO review_card (topic_id, ease, interval_days, repetitions, due_on, last_result) VALUES (?, 2.5, 1, 1, ?, 'GOOD')")
                    .params(topic, yesterday).update();
        }
        mvc.perform(get("/api/career")).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewsDue.length()").value(2))
                .andExpect(jsonPath("$.reviewsDoneToday").value(0));

        String attempt = mvc.perform(get("/api/reviews/" + FIRST)).andReturn().getResponse().getContentAsString();
        long seed = ((Number) JsonPath.read(attempt, "$.seed")).longValue();
        mvc.perform(post("/api/reviews/" + FIRST).header(LocalOnlyFilter.WRITE_HEADER, "1")
                        .contentType("application/json").content("{\"seed\":" + seed + ",\"answers\":{}}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/career")).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviewsDue.length()").value(1))
                .andExpect(jsonPath("$.reviewsDue[0].id").value(SECOND))
                .andExpect(jsonPath("$.reviewsDoneToday").value(1));
        Assertions.assertEquals(LocalDate.now(), jdbc.sql("SELECT reviewed_on FROM review_card WHERE topic_id = ?")
                .param(FIRST).query(Date.class).single().toLocalDate(), "the answered card should record today as its review day");
    }
}
