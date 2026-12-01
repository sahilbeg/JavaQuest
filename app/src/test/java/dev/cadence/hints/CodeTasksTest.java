package dev.cadence.hints;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.cadence.runner.TestRunResult;
import dev.cadence.runner.TestRunResult.TestCaseResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CodeTasksTest {

    private static final Path REPO = Path.of("..").toAbsolutePath().normalize();
    private static final Path RECEIPT = REPO.resolve("practice/module-01-basics/mini-project");
    private static final Path EXTRAS = REPO.resolve("tracks/web/practice/web-03-javascript-basics/topic-08-functions");

    private static TestRunResult run(List<TestCaseResult> tests) {
        boolean all = tests.stream().allMatch(TestCaseResult::passed);
        return new TestRunResult(all ? TestRunResult.Outcome.PASSED : TestRunResult.Outcome.FAILED, tests, List.of(), "", Duration.ZERO);
    }

    private static TestCaseResult test(String name, boolean passed) {
        return new TestCaseResult("C", name, passed, passed ? null : name + " failed ==> expected: <a> but was: <b>");
    }

    @Test
    @DisplayName("Java TODOs are read in order, each with the method it sits in")
    void readsJavaTasks() {
        var tasks = CodeTasks.read(RECEIPT.resolve("skeleton"));
        assertEquals(List.of(1, 2, 3), tasks.stream().map(CodeTasks.Task::number).toList(), "the receipt ticket has TODO 1 to 3");
        assertEquals(List.of("pricePerMinute", "fare", "receipt"), tasks.stream().map(CodeTasks.Task::owner).toList(),
                "each TODO belongs to the method around it");
    }

    @Test
    @DisplayName("JavaScript TODOs find their function, including an arrow function declared below a top-level TODO")
    void readsJavaScriptTasks() {
        var tasks = CodeTasks.read(EXTRAS.resolve("skeleton"));
        assertEquals(List.of("lineTotal", "extrasFor", "itemCost", "deliveryFor"), tasks.stream().map(CodeTasks.Task::owner).toList(),
                "each TODO belongs to its function");
    }

    @Test
    @DisplayName("The current task is the first one whose checks still fail")
    void currentTaskIsTheFirstWithFailingChecks() {
        var tasks = CodeTasks.read(RECEIPT.resolve("skeleton"));
        var latest = run(List.of(
                test("each bike type has its own price per minute", true),
                test("non-members pay the unlock fee and members get 30 free minutes", false),
                test("the receipt matches the design line for line", false),
                test("a member receipt shows the member fare", false),
                test("an unknown bike type gets a clear message", false)));
        var status = CodeTasks.status(tasks, RECEIPT.resolve("test"), latest);
        assertEquals(2, status.current().number(), "prices pass, so the fare (TODO 2) is next");
        assertEquals(1, status.done(), "one task is finished");
        assertEquals("non-members pay the unlock fee and members get 30 free minutes", status.currentFailures().getFirst().name(),
                "the failing check for the fare is the one to explain");
    }

    @Test
    @DisplayName("With no run yet, or code that doesn't compile, the first task is current")
    void nothingRunMeansTheFirstTask() {
        var tasks = CodeTasks.read(RECEIPT.resolve("skeleton"));
        assertEquals(1, CodeTasks.status(tasks, RECEIPT.resolve("test"), null).current().number(), "no run yet: start with TODO 1");
        var broken = new TestRunResult(TestRunResult.Outcome.COMPILE_ERROR, List.of(),
                List.of(new TestRunResult.CompileError("A.java", 3, "';' expected")), "", Duration.ZERO);
        var status = CodeTasks.status(tasks, RECEIPT.resolve("test"), broken);
        assertTrue(!status.compiles(), "a compile error is reported as such");
    }

    @Test
    @DisplayName("When every check passes, no task is current")
    void allPassingMeansNoCurrentTask() {
        var tasks = CodeTasks.read(RECEIPT.resolve("skeleton"));
        var latest = run(List.of(test("each bike type has its own price per minute", true),
                test("non-members pay the unlock fee and members get 30 free minutes", true),
                test("the receipt matches the design line for line", true)));
        assertNull(CodeTasks.status(tasks, RECEIPT.resolve("test"), latest).current(), "everything is done");
    }

    @Test
    @DisplayName("A task no check refers to counts as done once a later task is done")
    void unlinkedTaskIsDoneWhenALaterTaskIs(@TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("skeleton"));
        Files.createDirectories(dir.resolve("test"));
        Files.writeString(dir.resolve("skeleton/Shop.java"), """
                public class Shop {
                    // TODO 1: add @Override above the next method when you extend Base
                    // TODO 2: return the total in paise
                    public static long total() {
                        return 0;
                    }
                }
                """);
        Files.writeString(dir.resolve("test/ShopTest.java"), """
                class ShopTest {
                    @Test
                    @DisplayName("the total is right")
                    void total() {
                        assertEquals(5, Shop.total(), "five paise");
                    }
                    @Test
                    @DisplayName("the class is set up")
                    void setUp() {
                        assertTrue(true);
                    }
                }
                """);
        var tasks = CodeTasks.read(dir.resolve("skeleton"));
        assertEquals("total", tasks.get(1).owner(), "TODO 2 belongs to total()");
        var status = CodeTasks.status(tasks, dir.resolve("test"),
                run(List.of(test("the total is right", true), test("the class is set up", false))));
        assertNull(status.current(), "TODO 2 passes, so TODO 1 before it counts as done too");
    }

    @Test
    @DisplayName("Most TODOs in every course link to a check, so hints can follow the learner's progress")
    void mostTodosLinkToAChecks() throws Exception {
        int tasks = 0;
        int linked = 0;
        try (Stream<Path> dirs = Stream.concat(Files.walk(REPO.resolve("practice"), 3), Files.walk(REPO.resolve("tracks/web/practice"), 3))) {
            for (Path skeleton : dirs.filter(p -> p.getFileName().toString().equals("skeleton")).toList()) {
                var checks = CodeTasks.checks(skeleton.resolveSibling("test"));
                for (var task : CodeTasks.read(skeleton)) {
                    tasks++;
                    var reference = task.reference();
                    if (reference != null && checks.stream().anyMatch(c -> reference.matcher(c.body()).find())) {
                        linked++;
                    }
                }
            }
        }
        assertTrue(tasks > 1000, "the courses have well over a thousand TODOs, found " + tasks);
        assertTrue(linked * 100 / tasks >= 70, "at least 70% of TODOs should link to a check; " + linked + " of " + tasks + " do");
    }
}
