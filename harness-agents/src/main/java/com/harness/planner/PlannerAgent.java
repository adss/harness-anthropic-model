package com.harness.planner;

import com.harness.lib.ClaudeClient;
import com.harness.lib.PRContext;
import com.harness.lib.ReportParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Planner Agent.
 *
 * <p>Reads a Pull Request and produces a {@link ReviewContract} — a
 * structured document that governs all subsequent review phases.
 *
 * <h2>Design</h2>
 * <ul>
 *   <li>Uses {@link ClaudeClient} (mockable — auto-selects live/mock mode).</li>
 *   <li>Risk level is read from the contract's {@code ## Risk Level} section
 *       via {@link ReportParser#extractRiskLevel}, not guessed from keyword
 *       matching across the whole document.</li>
 *   <li>Required checks are detected from the {@code ## Required Validations}
 *       section only, not the full document, to avoid false positives from
 *       the word "coverage" appearing in unrelated risk sections.</li>
 * </ul>
 */
public class PlannerAgent {

    private static final String PROMPT = loadPrompt("planner.md");

    private final ClaudeClient client;

    public PlannerAgent() {
        this.client = ClaudeClient.create(PROMPT, PlannerAgent::mockResponder);
    }

    /** For tests: inject a pre-configured client (e.g. a test-double). */
    public PlannerAgent(ClaudeClient client) {
        this.client = client;
    }

    // ------------------------------------------------------------------

    public ReviewContract run(PRContext pr) {
        String userMessage = buildUserMessage(pr);
        String content = client.send(userMessage);

        String riskLevel       = ReportParser.extractRiskLevel(content);
        List<String> checks    = detectRequiredChecks(content);

        return new ReviewContract(
                pr.prNumber(),
                Instant.now().toString(),
                content,
                riskLevel,
                checks
        );
    }

    // ------------------------------------------------------------------

    private String buildUserMessage(PRContext pr) {
        String filesSection = pr.changedFiles().stream()
                .map(f -> "- `" + f.get("filename") + "` "
                        + "(+" + f.getOrDefault("additions", "0")
                        + " -" + f.getOrDefault("deletions", "0") + ")")
                .collect(Collectors.joining("\n"));

        return """
                ## Pull Request #%d

                **Title:** %s
                **Author:** %s
                **Branch:** %s -> %s

                **Description:**
                %s

                **Changed Files:**
                %s

                **Diff Summary:**
                %s

                Please produce the Review Contract for this Pull Request.
                """.formatted(
                pr.prNumber(), pr.title(), pr.author(),
                pr.headBranch(), pr.baseBranch(),
                pr.description(), filesSection, pr.diffSummary());
    }

    private static final Map<String, String> CHECK_PATTERNS = Map.of(
            "unit_tests",        "unit test",
            "integration_tests", "integration test",
            "security_scan",     "spotbugs|find security bugs|security scan",
            "coverage",          "coverage|jacoco",
            "static_analysis",   "static analysis|checkstyle|spotbugs",
            "e2e_tests",         "end.to.end|e2e|playwright|selenium"
    );

    private List<String> detectRequiredChecks(String contract) {
        String section = ReportParser.extractSection(contract, "Required Validations");
        String haystack = section.isEmpty() ? contract : section;
        String lower = haystack.toLowerCase();

        return CHECK_PATTERNS.entrySet().stream()
                .filter(e -> Pattern.compile(e.getValue())
                        .matcher(lower).find())
                .map(Map.Entry::getKey)
                .collect(Collectors.toList());
    }

    // ------------------------------------------------------------------
    // Prompt loader
    // ------------------------------------------------------------------

    static String loadPrompt(String name) {
        try (InputStream is = PlannerAgent.class.getClassLoader()
                .getResourceAsStream("prompts/" + name)) {
            if (is == null) {
                throw new IllegalStateException("Prompt not found: prompts/" + name);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load prompt: " + name, e);
        }
    }

    // ------------------------------------------------------------------
    // Mock responder
    // ------------------------------------------------------------------

    static String mockResponder(String system,
                                java.util.List<String> history) {
        return """
                # Review Contract

                ## PR Context

                This change introduces a percentage discount for PREMIUM-tier customers
                at checkout, applied when a customer has placed more than 10 orders.
                It affects pricing displayed to end users and the final order total,
                so correctness has a direct revenue impact.

                ## Scope

                - `src/main/java/com/example/checkout/service/DiscountService.java`
                - `src/main/java/com/example/checkout/repository/OrderRepository.java`
                - `src/main/java/com/example/checkout/web/CheckoutController.java`

                ## Expected Behaviour

                - Discount applies ONLY to customers with `tier == PREMIUM`.
                - Discount is 10% once a customer has placed more than 10 orders.
                - Discount must never exceed 20% under any combination of inputs.
                - `applyDiscount` must reject negative discount values.
                - `applyDiscount` must reject discounts above 0.20 (MAX_DISCOUNT).
                - `applyDiscount` must reject negative prices.

                ## Business Risks

                - Incorrect tier check could grant discounts to non-PREMIUM customers,
                  directly reducing margin.
                - A discount fraction greater than 1.0, if not validated, would produce
                  a negative price.

                ## Technical Risks

                - Order count determined via `customer.getOrders().size()` forces
                  Hibernate to materialise the entire lazy `orders` collection -- an
                  N+1 / unbounded-read pattern. Fix: use
                  `OrderRepository.countByCustomerId(Long)`.

                ## Security Risks

                - A02/A04: missing validation on discount fraction allows price
                  manipulation if `applyDiscount` is called with an attacker-controlled
                  value.
                - A01 (BOLA/IDOR): the checkout endpoint must verify the authenticated
                  principal matches the customer ID in the URL.

                ## Performance Risks

                - Loading the full `orders` collection per checkout request does not
                  scale with customer order history length.

                ## Required Validations

                - Unit Tests: PREMIUM above threshold, PREMIUM at/below threshold,
                  STANDARD customer, discount boundary values (0, 0.20, negative, >0.20),
                  negative price.
                - Integration Tests: checkout endpoint returns discounted total for PREMIUM
                  customer and full price for STANDARD customer.
                - Security Scan: SpotBugs + Find Security Bugs, zero HIGH/CRITICAL findings.
                - Coverage: minimum 80% JaCoCo line coverage on `DiscountService`.
                - Static Analysis: SpotBugs clean.

                ## Review Focus Areas

                1. Whether the tier check is present and correct.
                2. Whether order count uses `countByCustomerId` (COUNT query), not
                   `getOrders().size()` (full collection load).
                3. Whether `applyDiscount` validates all three input constraints.
                4. Whether the checkout endpoint enforces BOLA/IDOR authorisation.
                5. Whether the maximum discount cap (20%) is enforced even if
                   `PREMIUM_DISCOUNT` changes in future.

                ## Risk Level

                HIGH
                """;
    }
}
