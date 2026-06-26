package com.harness.lib;

import java.util.List;
import java.util.Map;

/**
 * Metadata about the Pull Request being reviewed.
 *
 * <p>Uses a Java 21 {@code record} — immutable, zero-boilerplate,
 * serialisable to JSON by Jackson without additional annotations.
 *
 * @param prNumber     the PR number (e.g. 425)
 * @param title        the PR title
 * @param description  the PR description / body
 * @param author       the PR author's username
 * @param baseBranch   the target branch (e.g. "main")
 * @param headBranch   the source branch (e.g. "feat/checkout-discount")
 * @param changedFiles list of changed-file maps, each containing at minimum
 *                     {@code "filename"} and optionally {@code "additions"},
 *                     {@code "deletions"}, {@code "content"}
 * @param diffSummary  a human-readable summary of the diff, passed verbatim
 *                     to the Planner prompt
 */
public record PRContext(
        int prNumber,
        String title,
        String description,
        String author,
        String baseBranch,
        String headBranch,
        List<Map<String, String>> changedFiles,
        String diffSummary
) {
    /** Convenience factory for the bundled demo PR #425. */
    public static PRContext demoPr() {
        return new PRContext(
                425,
                "feat: add checkout discount for premium customers",
                """
                Implements a tiered discount system for premium customers at checkout.
                Discounts are capped at 20% and applied only when the customer tier is PREMIUM.
                Negative discount values are explicitly rejected.

                Closes #412
                """,
                "jane.doe",
                "main",
                "feat/checkout-discount",
                List.of(
                        Map.of("filename", "src/main/java/com/example/checkout/service/DiscountService.java",
                               "additions", "78", "deletions", "12"),
                        Map.of("filename", "src/main/java/com/example/checkout/repository/OrderRepository.java",
                               "additions", "15", "deletions", "0"),
                        Map.of("filename", "src/main/java/com/example/checkout/web/CheckoutController.java",
                               "additions", "24", "deletions", "4")
                ),
                """
                DiscountService: new calculateDiscount() and applyDiscount() methods.
                OrderRepository: added countByCustomerId() derived query.
                CheckoutController: wires discount into the checkout response.
                """
        );
    }
}
