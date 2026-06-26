package com.harness.generator;


import com.harness.lib.ClaudeClient;
import com.harness.lib.CodeChange;
import com.harness.lib.ReportParser;
import com.harness.planner.PlannerAgent;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Generator Agent — adversarial code reviewer.
 *
 * <p>Performs technical review of code changes against a Review Contract.
 * Supports iterative revision: when the Evaluator rejects a PR, its
 * feedback is sent back to this agent as a follow-up message in the SAME
 * conversation, so Claude retains context of its prior findings.
 *
 * <h2>Conversation lifecycle</h2>
 * <p>One {@link GeneratorAgent} instance = one conversation. Call
 * {@link #run} once for the initial review, then {@link #revise} for each
 * subsequent iteration. Construct a new instance (or call
 * {@code client.reset()}) between independent PRs.
 */
public class GeneratorAgent {

    private static final String PROMPT = PlannerAgent.loadPrompt("generator.md");

    private final ClaudeClient client;

    public GeneratorAgent() {
        this.client = ClaudeClient.create(PROMPT, GeneratorAgent::mockResponder);
    }

    public GeneratorAgent(ClaudeClient client) {
        this.client = client;
    }

    // ------------------------------------------------------------------

    public ReviewReport run(int prNumber,
                            String contractContent,
                            List<CodeChange> changes,
                            int iteration) {
        String message = buildInitialMessage(contractContent, changes);
        String raw = client.send(message);
        return parseReport(prNumber, iteration, raw);
    }

    public ReviewReport revise(int prNumber,
                               String feedback,
                               int iteration,
                               List<CodeChange> updatedChanges) {
        String changesSection = updatedChanges.isEmpty() ? "" :
                "\n\nHere is the updated code after the developer's fix:\n\n" +
                formatChanges(updatedChanges);

        String message = "REVISION REQUEST\n\n" +
                "The Evaluator has returned the following feedback:\n\n" +
                feedback + changesSection +
                "\n\nPlease revise your findings and reissue your complete " +
                "review report, including the Summary block.";

        String raw = client.send(message);
        return parseReport(prNumber, iteration, raw);
    }

    // ------------------------------------------------------------------

    private String buildInitialMessage(String contractContent,
                                       List<CodeChange> changes) {
        return "## Review Contract\n\n" + contractContent +
                "\n\n---\n\n## Code Changes\n\n" + formatChanges(changes) +
                "\n\nPlease perform your review now.";
    }

    private String formatChanges(List<CodeChange> changes) {
        return changes.stream()
                .map(c -> "### " + c.filename() + "\n" +
                          "**Changes:** +" + c.additions() + " -" + c.deletions() +
                          "\n\n```java\n" + c.content() + "\n```")
                .collect(Collectors.joining("\n\n"));
    }

    private ReviewReport parseReport(int prNumber, int iteration, String raw) {
        Map<String, Integer> counts = ReportParser.extractSeverityCounts(raw);
        int total = ReportParser.extractTotalFindings(raw, counts);
        String recommendation = ReportParser.extractRecommendation(raw);

        return new ReviewReport(
                prNumber, iteration, Instant.now().toString(), raw,
                recommendation, total,
                counts.get("critical"), counts.get("high"),
                counts.get("medium"), counts.get("low"), counts.get("info"));
    }

    // ------------------------------------------------------------------
    // Mock responders
    // ------------------------------------------------------------------

    private static final String ITERATION_1_REPORT = """
            ## Code Review

            ### Finding 1

            **Severity:** High
            **Category:** Performance
            **Location:** DiscountService.java:45

            **Issue:**
            `calculateDiscount` determines order count by calling
            `customer.getOrders().size()`, forcing Hibernate to materialise the
            entire lazy `orders` collection.

            **Evidence:**
            ```java
            if (customer.getOrders().size() > ORDER_THRESHOLD) {
            ```

            **Why this matters:**
            Every checkout request for a customer with a large order history loads
            that entire history into memory to compute its length. This does not
            scale and will degrade checkout latency as order histories grow.

            **Recommendation:**
            Replace with `orderRepository.countByCustomerId(customer.getId())`,
            a single `SELECT COUNT(*)` query.

            ### Finding 2

            **Severity:** Critical
            **Category:** Bug
            **Location:** DiscountService.java:40

            **Issue:**
            `calculateDiscount` does not check `customer.getTier()` before
            applying the discount. Any customer with more than 10 orders receives
            10%, regardless of tier.

            **Evidence:**
            ```java
            public BigDecimal calculateDiscount(Customer customer) {
                if (customer.getOrders().size() > ORDER_THRESHOLD) {
                    return PREMIUM_DISCOUNT;
                }
                return BigDecimal.ZERO;
            }
            ```

            **Why this matters:**
            The Review Contract states the discount must apply ONLY to PREMIUM
            customers. STANDARD customers with more than 10 orders also receive
            the 10% discount, directly reducing margin on those orders.

            **Recommendation:**
            Add `if (customer.getTier() != CustomerTier.PREMIUM) { return BigDecimal.ZERO; }`
            as the FIRST check in `calculateDiscount`, before the order-count check.

            ### Finding 3

            **Severity:** Critical
            **Category:** Bug
            **Location:** DiscountService.java:55

            **Issue:**
            `applyDiscount` performs no validation on either argument. A negative
            `discount` increases the price; a `discount` greater than `MAX_DISCOUNT`
            silently exceeds the contractual cap; a negative `price` is accepted.

            **Evidence:**
            ```java
            public BigDecimal applyDiscount(BigDecimal price, BigDecimal discount) {
                return price.multiply(BigDecimal.ONE.subtract(discount));
            }
            ```

            **Why this matters:**
            A negative discount would charge the customer MORE than the list price
            with no indication why. A discount above 1.0 produces a negative price
            (the customer is effectively paid to buy). Both are silent data-corruption
            bugs with direct financial impact.

            **Recommendation:**
            Validate at method entry: `price >= 0`, `discount >= 0`,
            `discount <= MAX_DISCOUNT`. Throw `IllegalArgumentException` with a
            descriptive message for each violation.

            ## Summary

            - Total findings: 3
            - Critical: 2 | High: 1 | Medium: 0 | Low: 0 | Info: 0
            - Recommendation: REJECT
            """;

    private static final String ITERATION_2_REPORT = """
            ## Code Review (Revised — Iteration 2)

            I have re-examined the updated `DiscountService.java` supplied in this
            revision request.

            ### Finding 1 — RESOLVED

            **Severity:** High (was: High)
            **Location:** DiscountService.java (previously line 45)

            `calculateDiscount` now calls
            `orderRepository.countByCustomerId(customer.getId())` — a single
            `SELECT COUNT(*)` query. The N+1 / collection-load pattern is resolved.

            ### Finding 2 — RESOLVED

            **Severity:** Critical (was: Critical)
            **Location:** DiscountService.java (previously line 40)

            `calculateDiscount` now checks `customer.getTier() != CustomerTier.PREMIUM`
            as the FIRST condition and returns `BigDecimal.ZERO` immediately for
            non-PREMIUM customers, before any repository call. This matches the
            Review Contract's "Expected Behaviour" exactly.

            ### Finding 3 — RESOLVED

            **Severity:** Critical (was: Critical)
            **Location:** DiscountService.java (previously line 55)

            `applyDiscount` now validates `price >= 0`, `discount >= 0`, and
            `discount <= MAX_DISCOUNT` (0.20), throwing `IllegalArgumentException`
            with a descriptive message for each violation. This closes the
            negative-price and discount-overflow issues.

            ### Finding 4

            **Severity:** Low
            **Category:** Standards
            **Location:** DiscountServiceFixed.java:80

            **Issue:**
            The three error messages in `applyDiscount` use slightly inconsistent
            phrasing: "must not be negative" vs "must not exceed". A consistent
            convention ("must be X" or "must not be Y" throughout) would improve
            readability.

            **Evidence:**
            ```java
            throw new IllegalArgumentException("price must not be negative, got: " + price);
            throw new IllegalArgumentException("discount must not be negative, got: " + discount);
            throw new IllegalArgumentException("discount must not exceed " + MAX_DISCOUNT + ", got: " + discount);
            ```

            **Why this matters:**
            Minor inconsistency only; flagged as the prompt requires findings to
            always be reported rather than silently approving.

            **Recommendation:**
            Optional: standardise on one phrasing convention. Not a merge blocker.

            ## Summary

            - Total findings: 4
            - Critical: 0 | High: 0 | Medium: 0 | Low: 1 | Info: 0
            - Recommendation: APPROVE_WITH_CHANGES
            """;

    static String mockResponder(String system, List<String> history) {
        // First call in conversation = iteration 1 (initial review).
        // Second call = iteration 2 (revision after Evaluator feedback).
        return history.size() <= 2 ? ITERATION_1_REPORT : ITERATION_2_REPORT;
    }
}
