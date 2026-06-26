package com.harness.evaluator;

/**
 * Quality metrics collected from the target project's Maven build.
 *
 * <p>Every field is {@link Boolean} (boxed) or {@link Double} (boxed) rather
 * than a primitive, so {@code null} is a meaningful third state: "not
 * collected / tool not run". The Evaluator prompt renders {@code null} as
 * "Not reported" and treats it as a gate FAIL unless the Review Contract
 * explicitly excludes that check — making an uncollected metric visible and
 * blocking rather than silently passing.
 *
 * @param buildPassed        true if {@code mvn verify} exited 0
 * @param unitTestsPassed    true if all JUnit tests passed
 * @param unitTestCount      total number of tests executed
 * @param unitTestFailures   number of failing tests
 * @param coveragePercent    JaCoCo line coverage percentage (0–100), or null
 * @param lintPassed         true if SpotBugs found zero HIGH/CRITICAL issues
 * @param lintErrorCount     number of HIGH/CRITICAL SpotBugs findings
 * @param e2eTestsPassed     true if E2E tests passed; null if not run
 */
public record QualityMetrics(
        Boolean buildPassed,
        Boolean unitTestsPassed,
        int unitTestCount,
        int unitTestFailures,
        Double coveragePercent,
        Boolean lintPassed,
        int lintErrorCount,
        Boolean e2eTestsPassed
) {
    /** Convenience factory for mock/test use with all-passing metrics. */
    public static QualityMetrics passing(double coveragePct, int testCount) {
        return new QualityMetrics(
                true, true, testCount, 0, coveragePct, true, 0, null);
    }
}
