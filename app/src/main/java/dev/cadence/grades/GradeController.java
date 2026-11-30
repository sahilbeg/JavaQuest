package dev.cadence.grades;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** The all-time grade panel: how many onboarding-check answers were right, overall and per ticket. Read-only. */
@RestController
public class GradeController {

    private final QuizGrades grades;

    public GradeController(QuizGrades grades) {
        this.grades = grades;
    }

    @GetMapping("/api/grades")
    public QuizGrades.Report grades() {
        return grades.report();
    }
}
