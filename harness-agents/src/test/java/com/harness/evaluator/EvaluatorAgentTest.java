package com.harness.evaluator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class EvaluatorAgentTest {

    private EvaluatorAgent agent;

    private static final String CONTRACT = """
            ## Required Validations
            - Coverage: minimum 80%
            - Security: zero Critical/High findings
            """;

    private static final String REVIEW_REJECT =
            "## Summary\n- Total findings: 3\n" +
            "- Critical: 2 | High: 1 | Medium: 0 | Low: 0 | Info: 0\n" +
            "- Recommendation: REJECT\n";

    private static final String SECURITY_PASS =
            "## Verdict\n**Result:** PASS\n" +
            "**Critical Findings:** 0\n**High Findings:** 0\n" +
            "**Justification:** Clean.\n";

    private static QualityMetrics goodMetrics() {
        return QualityMetrics.passing(94.3, 18);
    }

    @BeforeEach
    void setUp() {
        agent = new EvaluatorAgent();  // auto-selects mock mode
    }

    @Test
    @DisplayName("first call returns FAIL with blocking issues")
    void firstCallReturnsFail() {
        EvaluationResult result = agent.run(
                425, CONTRACT, REVIEW_REJECT, SECURITY_PASS, goodMetrics());

        assertThat(result.verdict()).isEqualTo("FAIL");
        assertThat(result.approved()).isFalse();
        assertThat(result.blockingIssues()).isNotEmpty();
    }

    @Test
    @DisplayName("second call in same conversation returns PASS")
    void secondCallReturnsPass() {
        // First call exhausts turn 1 mock response
        agent.run(425, CONTRACT, REVIEW_REJECT, SECURITY_PASS, goodMetrics());

        // Second call gets turn 2 mock response
        EvaluationResult result = agent.run(
                425, CONTRACT, REVIEW_REJECT, SECURITY_PASS, goodMetrics());

        assertThat(result.verdict()).isEqualTo("PASS");
        assertThat(result.approved()).isTrue();
        assertThat(result.blockingIssues()).isEmpty();
    }

    @Test
    @DisplayName("blocking issues are extracted from the report")
    void blockingIssuesExtracted() {
        EvaluationResult result = agent.run(
                425, CONTRACT, REVIEW_REJECT, SECURITY_PASS, goodMetrics());

        assertThat(result.blockingIssues())
                .anyMatch(s -> s.contains("calculateDiscount"))
                .anyMatch(s -> s.contains("applyDiscount"));
    }

    @Test
    @DisplayName("feedback section is populated")
    void feedbackPopulated() {
        EvaluationResult result = agent.run(
                425, CONTRACT, REVIEW_REJECT, SECURITY_PASS, goodMetrics());

        assertThat(result.feedback()).isNotBlank();
    }

    @Test
    @DisplayName("QualityMetrics.passing() factory produces correct values")
    void qualityMetricsPassingFactory() {
        QualityMetrics m = QualityMetrics.passing(94.3, 18);

        assertThat(m.buildPassed()).isTrue();
        assertThat(m.unitTestsPassed()).isTrue();
        assertThat(m.unitTestCount()).isEqualTo(18);
        assertThat(m.coveragePercent()).isEqualTo(94.3);
        assertThat(m.lintPassed()).isTrue();
        assertThat(m.e2eTestsPassed()).isNull(); // Not run
    }
}
