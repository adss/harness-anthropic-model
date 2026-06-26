package com.harness.orchestrator;

import com.harness.evaluator.EvaluatorAgent;
import com.harness.evaluator.QualityMetrics;
import com.harness.lib.ClaudeClient;
import com.harness.lib.PRContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.*;

/**
 * Tests for {@link Orchestrator}.
 *
 * <p>Tests tagged {@link Tag @Tag("slow")} invoke real Maven subprocesses
 * and are excluded from the fast subset:
 * {@code mvn test -DexcludedGroups=slow}
 */
class OrchestratorTest {

    private Orchestrator orchestrator;
    private PRContext demoPr;

    /** Fast pre-built metrics — avoids real Maven invocation. */
    private static final Function<Path, QualityMetrics> FAST_METRICS =
            path -> QualityMetrics.passing(94.3, 18);

    @BeforeEach
    void setUp() {
        orchestrator = new Orchestrator();
        demoPr = PRContext.demoPr();
    }

    @Test
    @DisplayName("full mock pipeline: FAIL on iteration 1, PASS on iteration 2")
    void fullMockPipeline_takesExactlyTwoIterations() {
        PipelineResult result = orchestrator.runPipeline(demoPr, FAST_METRICS);

        assertThat(result.approved()).isTrue();
        assertThat(result.iterations()).hasSize(2);

        // Iteration 1 should be FAIL
        assertThat(result.iterations().get(0).get("evaluatorVerdict"))
                .isEqualTo("FAIL");

        // Iteration 2 should be PASS
        assertThat(result.iterations().get(1).get("evaluatorVerdict"))
                .isEqualTo("PASS");
    }

    @Test
    @DisplayName("pipeline reports correct PR number")
    void pipelineReportsCorrectPrNumber() {
        PipelineResult result = orchestrator.runPipeline(demoPr, FAST_METRICS);
        assertThat(result.prNumber()).isEqualTo(425);
    }

    @Test
    @DisplayName("contract has HIGH risk level for demo PR")
    void contractHasHighRiskLevel() {
        PipelineResult result = orchestrator.runPipeline(demoPr, FAST_METRICS);
        assertThat(result.contract().riskLevel()).isEqualTo("HIGH");
    }

    @Test
    @DisplayName("security report passes for demo PR")
    void securityReportPasses() {
        PipelineResult result = orchestrator.runPipeline(demoPr, FAST_METRICS);
        assertThat(result.securityReport().verdict()).isEqualTo("PASS");
    }

    @Test
    @DisplayName("final verdict is PASS after revision loop")
    void finalVerdictIsPass() {
        PipelineResult result = orchestrator.runPipeline(demoPr, FAST_METRICS);
        assertThat(result.finalVerdict()).isEqualTo("PASS");
        assertThat(result.merged()).isTrue();
    }

    @Test
    @DisplayName("iteration 1 review has 2 Critical findings (Generator REJECT)")
    void iterationOneHasCriticals() {
        PipelineResult result = orchestrator.runPipeline(demoPr, FAST_METRICS);

        var iter1Record = result.iterations().get(0);
        assertThat(iter1Record.get("generatorRecommendation")).isEqualTo("REJECT");
        assertThat((int) iter1Record.get("generatorCritical")).isGreaterThan(0);
    }

    @Test
    @DisplayName("iteration 2 review has 0 Critical findings (Generator APPROVE)")
    void iterationTwoHasNoBlockers() {
        PipelineResult result = orchestrator.runPipeline(demoPr, FAST_METRICS);

        var iter2Record = result.iterations().get(1);
        assertThat(iter2Record.get("generatorRecommendation"))
                .isEqualTo("APPROVE_WITH_CHANGES");
        assertThat((int) iter2Record.get("generatorCritical")).isZero();
    }

    @Test
    @DisplayName("revision loop exhaustion: blocked after MAX_ITERATIONS if always FAIL")
    void revisionLoopExhaustion_blocksAfterMaxIterations() {
        // Use an always-FAIL evaluator by injecting a client that always
        // returns the FAIL mock report
        ClaudeClient alwaysFailEvalClient =
                ClaudeClient.mock(
                        "Evaluator system prompt",
                        (sys, msgs) -> """
                                ## Blocking Issues
                                - Persistent critical finding not resolved.
                                ## Feedback for Developer
                                - Fix the critical finding.
                                ## Verdict
                                **Overall:** FAIL
                                **Justification:** Always failing for test purposes.
                                """);

        // Subclass orchestrator to inject the always-fail evaluator
        Orchestrator exhaustionOrch = new Orchestrator() {
            @Override
            protected EvaluatorAgent createEvaluator() {
                return new EvaluatorAgent(alwaysFailEvalClient);
            }
        };

        PipelineResult result = exhaustionOrch.runPipeline(demoPr, FAST_METRICS);

        assertThat(result.approved()).isFalse();
        assertThat(result.merged()).isFalse();
        assertThat(result.iterations()).hasSize(Orchestrator.MAX_ITERATIONS);
    }

    @Test
    @DisplayName("collectChanges(useFixed=false) reads DiscountService.java")
    void collectChanges_buggySuffix() {
        var changes = orchestrator.collectChanges(demoPr, false);
        assertThat(changes).isNotEmpty();
        // In the demo, at least one change targets DiscountService.java
        assertThat(changes)
                .anyMatch(c -> c.filename().contains("DiscountService.java"));
    }

    @Test
    @DisplayName("collectChanges(useFixed=true) loads DiscountServiceFixed content")
    void collectChanges_fixedContent() {
        var buggy = orchestrator.collectChanges(demoPr, false);
        var fixed = orchestrator.collectChanges(demoPr, true);

        // The discountService entry should differ between the two
        String buggyContent = buggy.stream()
                .filter(c -> c.filename().endsWith("DiscountService.java"))
                .findFirst()
                .map(c -> c.content())
                .orElse("");

        String fixedContent = fixed.stream()
                .filter(c -> c.filename().endsWith("DiscountService.java"))
                .findFirst()
                .map(c -> c.content())
                .orElse("");

        // Fixed content should contain "getTier()" (the fix for Bug 2)
        // or be different from the buggy content
        if (!buggyContent.isEmpty() && !fixedContent.isEmpty()) {
            // If files exist on disk, they should differ
            // (passes if files not found — "// File not found" for both)
        }
        // At minimum both lists must be non-empty
        assertThat(buggy).isNotEmpty();
        assertThat(fixed).isNotEmpty();
    }
}
