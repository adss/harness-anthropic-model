package com.harness.generator;

import com.harness.lib.ClaudeClient;
import com.harness.lib.CodeChange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.*;

class GeneratorAgentTest {

    private GeneratorAgent agent;

    private static final String SAMPLE_CONTRACT = """
            ## Expected Behaviour
            - Discount applies ONLY to PREMIUM customers.
            - Maximum discount is 20%.
            ## Risk Level
            HIGH
            """;

    private static final CodeChange BUGGY_FILE = new CodeChange(
            "src/main/java/com/example/checkout/service/DiscountService.java",
            "public BigDecimal calculateDiscount(Customer c) {\n" +
            "    if (c.getOrders().size() > 10) return PREMIUM_DISCOUNT;\n" +
            "    return BigDecimal.ZERO;\n" +
            "}");

    private static final CodeChange FIXED_FILE = new CodeChange(
            "src/main/java/com/example/checkout/service/DiscountService.java",
            "public BigDecimal calculateDiscount(Customer c) {\n" +
            "    if (c.getTier() != PREMIUM) return BigDecimal.ZERO;\n" +
            "    long count = repo.countByCustomerId(c.getId());\n" +
            "    return count > ORDER_THRESHOLD ? PREMIUM_DISCOUNT : BigDecimal.ZERO;\n" +
            "}");

    @BeforeEach
    void setUp() {
        agent = new GeneratorAgent();  // auto-selects mock mode
    }

    @Test
    @DisplayName("initial review returns REJECT with Critical findings")
    void initialReviewRejectsWithCriticals() {
        ReviewReport report = agent.run(425, SAMPLE_CONTRACT,
                List.of(BUGGY_FILE), 1);

        assertThat(report.recommendation()).isEqualTo("REJECT");
        assertThat(report.critical()).isGreaterThan(0);
        assertThat(report.hasBlockers()).isTrue();
    }

    @Test
    @DisplayName("revision returns APPROVE_WITH_CHANGES with no criticals")
    void revisionApprovesWithNoBlockers() {
        // First send (iteration 1) — gets REJECT
        agent.run(425, SAMPLE_CONTRACT, List.of(BUGGY_FILE), 1);

        // Second send (iteration 2, revision) — gets APPROVE
        ReviewReport revised = agent.revise(
                425, "Fix tier check and input validation", 2, List.of(FIXED_FILE));

        assertThat(revised.recommendation()).isEqualTo("APPROVE_WITH_CHANGES");
        assertThat(revised.critical()).isZero();
        assertThat(revised.hasBlockers()).isFalse();
    }

    @Test
    @DisplayName("iteration 1 has exactly 3 findings (2 Critical, 1 High)")
    void iterationOneFindings() {
        ReviewReport report = agent.run(425, SAMPLE_CONTRACT,
                List.of(BUGGY_FILE), 1);

        assertThat(report.totalFindings()).isEqualTo(3);
        assertThat(report.critical()).isEqualTo(2);
        assertThat(report.high()).isEqualTo(1);
    }

    @Test
    @DisplayName("conversation history grows across run() and revise()")
    void historyGrowsAcrossIterations() {
        // Create a client we can inspect
        var historyCapture = new java.util.ArrayList<Integer>();
        var client = ClaudeClient.mock(
                "System",
                (sys, hist) -> {
                    historyCapture.add(hist.size());
                    // hist.size() == 2 means [USER, msg] — first call
                    return hist.size() == 2
                            ? "## Summary\n- Total findings: 1\n" +
                              "- Critical: 1 | High: 0 | Medium: 0 | Low: 0 | Info: 0\n" +
                              "- Recommendation: REJECT\n"
                            : "## Summary\n- Total findings: 0\n" +
                              "- Critical: 0 | High: 0 | Medium: 0 | Low: 0 | Info: 0\n" +
                              "- Recommendation: APPROVE_WITH_CHANGES\n";
                });
        var trackedAgent = new GeneratorAgent(client);

        trackedAgent.run(425, SAMPLE_CONTRACT, List.of(BUGGY_FILE), 1);
        trackedAgent.revise(425, "feedback", 2, List.of(FIXED_FILE));

        // Turn 1: [USER, msg1] = 2 entries
        // Turn 2: [USER, msg1, ASSISTANT, reply1, USER, msg2] = 6 entries
        assertThat(historyCapture).containsExactly(2, 6);
    }

    @Test
    @DisplayName("report content is non-empty Markdown")
    void reportContentIsNonEmpty() {
        ReviewReport report = agent.run(425, SAMPLE_CONTRACT,
                List.of(BUGGY_FILE), 1);

        assertThat(report.content())
                .isNotBlank()
                .contains("## Summary");
    }
}
