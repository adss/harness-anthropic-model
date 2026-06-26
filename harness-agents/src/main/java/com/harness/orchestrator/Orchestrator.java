package com.harness.orchestrator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.harness.evaluator.EvaluationResult;
import com.harness.evaluator.EvaluatorAgent;
import com.harness.evaluator.MetricsCollector;
import com.harness.evaluator.QualityMetrics;
import com.harness.generator.GeneratorAgent;
import com.harness.generator.ReviewReport;
import com.harness.lib.CodeChange;
import com.harness.lib.PRContext;
import com.harness.planner.PlannerAgent;
import com.harness.planner.ReviewContract;
import com.harness.security.SecurityAgent;
import com.harness.security.SecurityReport;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Coordinates the Planner → Security → [Generator ↔ Evaluator]* → Merge Gate
 * pipeline for a single Pull Request.
 *
 * <h2>Revision loop</h2>
 * <p>The Generator and Evaluator each hold ONE conversation across all
 * iterations (single instance, reused). This means:
 * <ul>
 *   <li>Generator turn 1 = iteration 1 (initial review)</li>
 *   <li>Generator turn 2 = iteration 2 (revision after Evaluator feedback)</li>
 *   <li>Evaluator turn 1 = iteration 1 → FAIL (mock)</li>
 *   <li>Evaluator turn 2 = iteration 2 → PASS (mock)</li>
 * </ul>
 *
 * <h2>Metrics injection</h2>
 * <p>{@link #runPipeline(PRContext, Function)} accepts an optional
 * {@code collectMetrics} function for testing (pass pre-built
 * {@link QualityMetrics} without running Maven). {@code null} defaults to
 * {@link MetricsCollector#collect}.
 *
 * <h2>Output</h2>
 * <p>Writes JSON and Markdown artefacts to {@link #CONTRACTS_DIR},
 * {@link #REPORTS_DIR}, and {@link #STATE_DIR} relative to the working
 * directory.
 */
public class Orchestrator {

    public static final int MAX_ITERATIONS = 3;

    static final Path CONTRACTS_DIR = Path.of("contracts");
    static final Path REPORTS_DIR   = Path.of("reports");
    static final Path STATE_DIR     = Path.of("state");

    /** Path to the target project, used by MetricsCollector and SecurityAgent. */
    static final Path TARGET_PROJECT = Path.of("../target-project");

    private static final ObjectMapper JSON = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT);

    // ------------------------------------------------------------------

    /**
     * Runs the full pipeline for the given PR.
     *
     * @param pr              PR metadata
     * @param collectMetrics  called once per iteration to supply
     *                        {@link QualityMetrics}; pass {@code null} to
     *                        use the real {@link MetricsCollector}
     * @return a {@link PipelineResult} with every intermediate artefact
     */
    public PipelineResult runPipeline(PRContext pr,
                                      Function<Path, QualityMetrics> collectMetrics) {

        Function<Path, QualityMetrics> collector =
                collectMetrics != null ? collectMetrics : MetricsCollector::collect;

        log("=== Harness Code Review — PR #%d: %s ===".formatted(
                pr.prNumber(), pr.title()));
        log("Mode: " + detectMode());

        // ── Step 1: Planner ──────────────────────────────────────────
        log("\n[1/4] Planner Agent — producing Review Contract...");
        PlannerAgent planner = new PlannerAgent();
        ReviewContract contract = planner.run(pr);
        saveJson(CONTRACTS_DIR.resolve("pr-%d-contract.json".formatted(pr.prNumber())),
                Map.of("prNumber", contract.prNumber(),
                       "generatedAt", contract.generatedAt(),
                       "riskLevel", contract.riskLevel(),
                       "requiredChecks", contract.requiredChecks(),
                       "content", contract.content()));
        log("      Risk level:      " + contract.riskLevel());
        log("      Required checks: " + contract.requiredChecks());

        // ── Step 2: Security ─────────────────────────────────────────
        log("\n[2/4] Security Agent — running SpotBugs and OWASP review...");
        SecurityAgent securityAgent = new SecurityAgent();
        List<CodeChange> initialChanges = collectChanges(pr, false);
        SecurityReport securityReport = securityAgent.run(
                pr.prNumber(), TARGET_PROJECT, contract.content(), initialChanges);
        saveMd(REPORTS_DIR.resolve("pr-%d-security.md".formatted(pr.prNumber())),
               securityReport.content());
        saveJson(REPORTS_DIR.resolve("pr-%d-security.json".formatted(pr.prNumber())),
                Map.of("verdict", securityReport.verdict(),
                       "critical", securityReport.critical(),
                       "high", securityReport.high()));
        log("      Verdict: %s (critical=%d high=%d tool_findings=%d)".formatted(
                securityReport.verdict(), securityReport.critical(),
                securityReport.high(), securityReport.toolFindings().size()));

        // ── Step 3: Generator ↔ Evaluator revision loop ──────────────
        GeneratorAgent generator = new GeneratorAgent();
        EvaluatorAgent evaluator = createEvaluator();

        List<ReviewReport> reviewReports = new ArrayList<>();
        List<EvaluationResult> evaluations = new ArrayList<>();
        List<Map<String, Object>> iterationHistory = new ArrayList<>();

        EvaluationResult evaluation = null;

        for (int iteration = 1; iteration <= MAX_ITERATIONS; iteration++) {
            log("\n[3/4] Iteration %d/%d".formatted(iteration, MAX_ITERATIONS));

            ReviewReport review;
            if (iteration == 1) {
                log("      Generator Agent — initial review...");
                review = generator.run(pr.prNumber(), contract.content(),
                        collectChanges(pr, false), iteration);
            } else {
                log("      Generator Agent — revising based on Evaluator feedback...");
                assert evaluation != null;
                review = generator.revise(pr.prNumber(),
                        evaluation.feedback(), iteration,
                        collectChanges(pr, true));
            }

            reviewReports.add(review);
            saveMd(REPORTS_DIR.resolve("pr-%d-review-iter-%d.md"
                    .formatted(pr.prNumber(), iteration)), review.content());
            saveJson(REPORTS_DIR.resolve("pr-%d-review-iter-%d.json"
                    .formatted(pr.prNumber(), iteration)),
                    Map.of("recommendation", review.recommendation(),
                           "critical", review.critical(),
                           "high", review.high(),
                           "medium", review.medium(),
                           "low", review.low()));
            log("      Recommendation: %s (C=%d H=%d M=%d L=%d)".formatted(
                    review.recommendation(), review.critical(),
                    review.high(), review.medium(), review.low()));

            // Quality metrics
            log("      Collecting quality metrics...");
            QualityMetrics metrics = collector.apply(TARGET_PROJECT);
            log("      Build=%s Coverage=%s Lint=%s".formatted(
                    bool(metrics.buildPassed()),
                    metrics.coveragePercent() != null
                            ? metrics.coveragePercent() + "%" : "N/A",
                    bool(metrics.lintPassed())));

            // Evaluator
            log("      Evaluator Agent — rendering verdict...");
            evaluation = evaluator.run(pr.prNumber(), contract.content(),
                    review.content(), securityReport.content(), metrics);
            evaluations.add(evaluation);
            saveMd(REPORTS_DIR.resolve("pr-%d-evaluation-iter-%d.md"
                    .formatted(pr.prNumber(), iteration)), evaluation.content());
            saveJson(REPORTS_DIR.resolve("pr-%d-evaluation-iter-%d.json"
                    .formatted(pr.prNumber(), iteration)),
                    Map.of("verdict", evaluation.verdict(),
                           "blockingIssues", evaluation.blockingIssues()));
            log("      Verdict: " + evaluation.verdict());
            evaluation.blockingIssues()
                    .forEach(issue -> log("        - " + issue));

            // Record iteration in history
            Map<String, Object> iterRec = new LinkedHashMap<>();
            iterRec.put("iteration", iteration);
            iterRec.put("generatorRecommendation", review.recommendation());
            iterRec.put("generatorCritical", review.critical());
            iterRec.put("generatorHigh", review.high());
            iterRec.put("evaluatorVerdict", evaluation.verdict());
            iterRec.put("blockingIssues", evaluation.blockingIssues());
            iterRec.put("metricsBuildPassed", metrics.buildPassed());
            iterRec.put("metricsCoverage", metrics.coveragePercent());
            iterRec.put("metricsLintPassed", metrics.lintPassed());
            iterationHistory.add(iterRec);

            if (evaluation.approved()) break;
        }

        // ── Step 4: Merge gate ────────────────────────────────────────
        assert evaluation != null;
        log("\n[4/4] Merge gate — final verdict after %d iteration(s): %s"
                .formatted(evaluations.size(), evaluation.verdict()));

        // Final canonical report
        saveMd(REPORTS_DIR.resolve("pr-%d-evaluation.md".formatted(pr.prNumber())),
               evaluation.content());
        saveJson(REPORTS_DIR.resolve("pr-%d-evaluation.json".formatted(pr.prNumber())),
                Map.of("verdict", evaluation.verdict(),
                       "iterations", evaluations.size(),
                       "blockingIssues", evaluation.blockingIssues()));

        boolean merged = evaluation.approved();
        String decisionText = merged
                ? "# Decision: PR #%d — APPROVED\n\n%s\n".formatted(
                        pr.prNumber(), evaluation.content())
                : "# Decision: PR #%d — BLOCKED\n\n%s\n".formatted(
                        pr.prNumber(), evaluation.content());
        saveMd(REPORTS_DIR.resolve("pr-%d-decision.md".formatted(pr.prNumber())),
               decisionText);

        // State file
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("prNumber", pr.prNumber());
        state.put("approved", merged);
        state.put("finalVerdict", evaluation.verdict());
        state.put("merged", merged);
        state.put("riskLevel", contract.riskLevel());
        state.put("iterations", iterationHistory);
        saveJson(STATE_DIR.resolve("pr-%d-state.json".formatted(pr.prNumber())), state);

        if (merged) {
            log("[merge_pr] GITEA_TOKEN not set — PR #" + pr.prNumber() +
                " would be MERGED (local-only mode)");
        } else {
            log("[block_pr] PR #" + pr.prNumber() + " BLOCKED. See reports/");
        }

        log("\nCompleted. approved=" + merged);

        return new PipelineResult(pr.prNumber(), contract, securityReport,
                reviewReports, evaluations, iterationHistory, merged);
    }

    // ------------------------------------------------------------------
    // Code change collection
    // ------------------------------------------------------------------

    /**
     * Builds the list of {@link CodeChange} objects reviewed by the
     * Generator.
     *
     * <p>When {@code useFixed=true}, the content of
     * {@code DiscountService.java} is replaced with
     * {@code DiscountServiceFixed.java}'s content (presented under the
     * original filename), representing "the developer pushed a fix".
     */
    List<CodeChange> collectChanges(PRContext pr, boolean useFixed) {
        List<CodeChange> changes = new ArrayList<>();
        for (Map<String, String> file : pr.changedFiles()) {
            String filename = file.get("filename");
            String content;

            if (useFixed && filename != null &&
                    filename.endsWith("DiscountService.java") &&
                    !filename.endsWith("DiscountServiceFixed.java")) {
                // Load the fixed version under the original filename
                content = loadJavaFile(TARGET_PROJECT,
                        "src/main/java/com/example/checkout/service/DiscountServiceFixed.java");
            } else if (filename != null) {
                content = loadJavaFile(TARGET_PROJECT, filename);
            } else {
                content = "// File not available";
            }

            int additions = parseInt(file.getOrDefault("additions", "0"));
            int deletions = parseInt(file.getOrDefault("deletions", "0"));
            changes.add(new CodeChange(filename, content, additions, deletions));
        }
        return changes;
    }

    private String loadJavaFile(Path repoRoot, String relativePath) {
        Path full = repoRoot.resolve(relativePath);
        try {
            return Files.readString(full);
        } catch (IOException e) {
            return "// File not found: " + relativePath;
        }
    }

    // ------------------------------------------------------------------
    // I/O helpers
    // ------------------------------------------------------------------

    private void saveJson(Path path, Map<String, ?> data) {
        try {
            Files.createDirectories(path.getParent());
            JSON.writeValue(path.toFile(), data);
        } catch (IOException e) {
            log("WARN: could not write " + path + ": " + e.getMessage());
        }
    }

    private void saveMd(Path path, String content) {
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, content);
        } catch (IOException e) {
            log("WARN: could not write " + path + ": " + e.getMessage());
        }
    }

    private static String bool(Boolean b) {
        return b == null ? "N/A" : (b ? "PASS" : "FAIL");
    }

    private static int parseInt(String s) {
        try { return Integer.parseInt(s); } catch (NumberFormatException e) { return 0; }
    }

    private static String detectMode() {
        String mode = System.getenv("HARNESS_CLAUDE_MODE");
        if (mode != null) return mode;
        String key = System.getenv("ANTHROPIC_API_KEY");
        return (key != null && !key.isBlank()) ? "live" : "mock";
    }

    static void log(String msg) {
        System.out.println(msg);
    }

    /**
     * Factory method for the {@link EvaluatorAgent}, overridable in tests
     * to inject always-fail or always-pass evaluators for revision-loop
     * exhaustion tests.
     */
    protected EvaluatorAgent createEvaluator() {
        return new EvaluatorAgent();
    }

    // ------------------------------------------------------------------
    // Entry point
    // ------------------------------------------------------------------

    public static void main(String[] args) {
        PRContext pr = PRContext.demoPr();
        String prEnv = System.getenv("PR_NUMBER");
        if (prEnv != null && !prEnv.isBlank()) {
            // rebuild PRContext with override PR number — same metadata
            pr = new PRContext(Integer.parseInt(prEnv), pr.title(),
                    pr.description(), pr.author(), pr.baseBranch(),
                    pr.headBranch(), pr.changedFiles(), pr.diffSummary());
        }

        Orchestrator orch = new Orchestrator();
        PipelineResult result = orch.runPipeline(pr, null);

        System.out.println("\n=== SUMMARY ===");
        System.out.println("PR #" + result.prNumber());
        System.out.println("Iterations: " + result.iterations().size());
        System.out.println("Final verdict: " + result.finalVerdict());
        System.out.println("Merged: " + result.merged());

        System.exit(result.approved() ? 0 : 1);
    }
}
