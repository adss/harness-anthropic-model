package com.harness.planner;

import com.harness.lib.PRContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class PlannerAgentTest {

    private PlannerAgent agent;
    private PRContext pr;

    @BeforeEach
    void setUp() {
        agent = new PlannerAgent();  // auto-selects mock mode (no API key)
        pr    = PRContext.demoPr();
    }

    @Test
    void run_returnsContractWithCorrectPrNumber() {
        ReviewContract contract = agent.run(pr);
        assertThat(contract.prNumber()).isEqualTo(425);
    }

    @Test
    void run_extractsRiskLevel() {
        ReviewContract contract = agent.run(pr);
        assertThat(contract.riskLevel())
                .isIn("LOW", "MEDIUM", "HIGH", "CRITICAL");
    }

    @Test
    void run_mockResponderReturnsHighRiskForDemoPr() {
        ReviewContract contract = agent.run(pr);
        assertThat(contract.riskLevel()).isEqualTo("HIGH");
    }

    @Test
    void run_detectsRequiredChecks() {
        ReviewContract contract = agent.run(pr);
        assertThat(contract.requiredChecks())
                .contains("unit_tests", "coverage", "security_scan");
    }

    @Test
    void run_contentIsNonEmpty() {
        ReviewContract contract = agent.run(pr);
        assertThat(contract.content())
                .isNotBlank()
                .contains("## Risk Level");
    }

    @Test
    void run_generatedAtIsIso8601() {
        ReviewContract contract = agent.run(pr);
        // Should parse as a valid Instant without throwing
        assertThatCode(() -> java.time.Instant.parse(contract.generatedAt()))
                .doesNotThrowAnyException();
    }
}
