package com.algebra.lusql;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** Stage P0.S1 smoke test: the test runner works and every package of the project exists. */
class SmokeTest {

    private static final List<String> PACKAGES = List.of(
            "catalog", "storage", "index", "lexer", "parser",
            "analyzer", "planner", "executor", "engine", "cli");

    @Test
    void testRunnerWorksAndAllPackagesLoad() {
        assertAll(
                () -> assertEquals(2, 1 + 1, "the test runner must run and add correctly"),
                () -> assertAll(PACKAGES.stream().map(name -> (org.junit.jupiter.api.function.Executable) () ->
                        assertDoesNotThrow(
                                () -> Class.forName("com.algebra.lusql." + name + ".package-info"),
                                "package com.algebra.lusql." + name + " must exist"))));
    }
}
