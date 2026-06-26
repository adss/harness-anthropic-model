package com.harness.evaluator;


import com.harness.lib.ClaudeClient;
import com.harness.lib.ReportParser;
import com.harness.planner.PlannerAgent;

import java.time.Instant;
import java.util.List;

/**
 * Evaluator Agent — production readiness gatekeeper.
 *
 * <p>Aggregates all quality signals (Generator report, Security report,
 * {@link QualityMetrics}) and asks Claude to render a binding PASS/FAIL
 * verdict against the Review Contract.
 *
 * <h2>Conversation lifecycle</h2>
 * <p>One {@link EvaluatorAgent} instance = one conversation (reused across
 * iterations so mock's turn-count dispatch aligns with iteration number).
 * The Orchestrator constructs ONE EvaluatorAgent before the loop and calls
 * {@link #run} once per iteration.
 *
 * <h2>Mock dispatch</h2>
 * <p>Iteration 1 (first {@link ClaudeClient#send} call) → FAIL with two
 * blocking issues matching the Generator's Critical findings.
 * Iteration 2 (second call) → PASS. This makes the full revision loop
 * demonstrable with zero API cost.
 */
public class EvaluatorAgent {

    static final double COVERAGE_THRESHOLD = 80.0;

    private static final String PROMPT = PlannerAgent.loadPrompt("evaluator.md");

    private final ClaudeClient client;

    public EvaluatorAgent() {
        this.client = ClaudeClient.create(PROMPT, EvaluatorAgent::mockResponder);
    }

    public EvaluatorAgent(ClaudeClient client) {
        this.client = client;
    }

    // ------------------------------------------------------------------

    public EvaluationResult run(int prNumber,
                                String contractContent,
                                String reviewReportContent,
                                String securityReportContent,
                                QualityMetrics metrics) {

        String message = buildMessage(contractContent, reviewReportContent,
                securityReportContent, metrics);
        String raw = client.send(message);

        String verdict = ReportParser.extractOverallVerdict(raw);

        String blockingSection = ReportParser.extractSection(raw, "Blocking Issues");
        List<String> blockingIssues = ReportParser.extractBulletList(blockingSection)
                .stream()
                .filter(s -> !"None.".equals(s))
                .toList();

        String feedback = ReportParser.extractSection(raw, "Feedback for Developer");

        return new EvaluationResult(
                prNumber, Instant.now().toString(),
                verdict, raw, feedback, blockingIssues, metrics);
    }

    // ------------------------------------------------------------------

    private String buildMessage(String contract,
                                String reviewReport,
                                String securityReport,
                                QualityMetrics m) {

        String cov = m.coveragePercent() != null
                ? m.coveragePercent() + "% (threshold: " + COVERAGE_THRESHOLD + "%)"
                : "Not reported (threshold: " + COVERAGE_THRESHOLD + "%)";

        String covStatus = m.coveragePercent() != null
                ? (m.coveragePercent() >= COVERAGE_THRESHOLD ? "PASS" : "FAIL")
                : "Not reported";

        String lint = m.lintPassed() != null
                ? (m.lintPassed() ? "PASS" : "FAIL") +
                  " (" + m.lintErrorCount() + " high/critical findings)"
                : "Not reported";

        String e2e = m.e2eTestsPassed() != null
                ? (m.e2eTestsPassed() ? "PASS" : "FAIL")
                : "Not run";

        return """
                ## Review Contract

                %s

                ---

                ## Code Review Report (Generator Agent)

                %s

                ---

                ## Security Review Report (Security Agent)

                %s

                ---

                ## Quality Metrics

                | Metric | Result | Detail |
                |--------|--------|--------|
                | Build | %s | mvn verify |
                | Unit Tests | %s | %d tests, %d failures |
                | Coverage | %s | %s |
                | Lint / SpotBugs | %s | SpotBugs + Find Security Bugs |
                | E2E Tests | %s | |

                Please produce the Production Readiness Report now.
                """.formatted(
                contract, reviewReport, securityReport,
                bool(m.buildPassed()),
                bool(m.unitTestsPassed()), m.unitTestCount(), m.unitTestFailures(),
                covStatus, cov,
                lint,
                e2e);
    }

    private static String bool(Boolean b) {
        return b == null ? "Not reported" : (b ? "PASS" : "FAIL");
    }

    // ------------------------------------------------------------------
    // Mock responders — turn-count dispatch
    // ------------------------------------------------------------------

    private static final String FAIL_REPORT = """
            # Production Readiness Report

            ## Gate Checks

            | Check | Result | Detail |
            |-------|--------|--------|
            | Build | PASS | mvn verify completed |
            | Unit Tests | PASS | 18 tests, 0 failures |
            | Coverage | PASS | 94.3% (threshold: 80%) |
            | Lint / SpotBugs | PASS | 0 high/critical findings |
            | Security Scan | PASS | 0 critical, 0 high |
            | E2E Tests | Not run | no E2E suite configured |
            | Code Review | FAIL | Generator recommendation is REJECT (2 Critical, 1 High) |

            ## Blocking Issues

            - Generator Finding 2 (Critical): `calculateDiscount` does not check \
            `customer.getTier()`, granting discounts to non-PREMIUM customers.
            - Generator Finding 3 (Critical): `applyDiscount` performs no input \
            validation, allowing negative discounts to increase price.

            ## Feedback for Developer

            - Add `if (customer.getTier() != CustomerTier.PREMIUM) { return BigDecimal.ZERO; }` \
            as the FIRST line of `calculateDiscount`, before the order-count check \
            (resolves Finding 2).
            - Add validation to `applyDiscount`: reject `price < 0`, `discount < 0`, \
            `discount > MAX_DISCOUNT` by throwing `IllegalArgumentException` \
            (resolves Finding 3).
            - Generator Finding 1 (High/Performance) should also be addressed: \
            replace `customer.getOrders().size()` with \
            `orderRepository.countByCustomerId(customer.getId())`.

            ## Verdict

            **Overall:** FAIL
            **Justification:** The build, tests, coverage, lint, and security gates all \
            pass. However, the Code Review gate fails because the Generator identified \
            two Critical findings and issued a REJECT recommendation. Any unresolved \
            Critical finding is an automatic FAIL per the decision framework. This PR \
            cannot be merged until both Critical findings are addressed.
            """;

    private static final String PASS_REPORT = """
            # Production Readiness Report

            ## Gate Checks

            | Check | Result | Detail |
            |-------|--------|--------|
            | Build | PASS | mvn verify completed |
            | Unit Tests | PASS | 18 tests, 0 failures |
            | Coverage | PASS | 94.3% (threshold: 80%) |
            | Lint / SpotBugs | PASS | 0 high/critical findings |
            | Security Scan | PASS | 0 critical, 0 high |
            | E2E Tests | Not run | no E2E suite configured |
            | Code Review | PASS | Generator recommendation is APPROVE_WITH_CHANGES \
            (0 Critical, 0 High, 1 Low) |

            ## Blocking Issues

            - None.

            ## Feedback for Developer

            - The one remaining Low finding (error message phrasing consistency in \
            `applyDiscount`) is non-blocking and may be addressed in a follow-up PR.
            - Good use of `OrderRepository.countByCustomerId` — this directly resolves \
            the N+1 pattern and aligns with the Review Contract's Technical Risks section.

            ## Verdict

            **Overall:** PASS
            **Justification:** All gate checks pass. The Generator's revised review \
            reports zero Critical and zero High findings with a recommendation of \
            APPROVE_WITH_CHANGES. The Security Agent's verdict is PASS. Coverage \
            (94.3%) exceeds the 80% threshold. Build, lint, and tests are all clean. \
            This PR meets all criteria defined in the Review Contract and may be merged.
            """;

    static String mockResponder(String system, List<String> history) {
        // First call in conversation (iteration 1) → FAIL
        // Second call (iteration 2, after revision) → PASS
        return history.size() <= 2 ? FAIL_REPORT : PASS_REPORT;
    }
}
