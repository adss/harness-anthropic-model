package com.example.checkout.service;

import com.example.checkout.model.Customer;
import com.example.checkout.model.CustomerTier;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;

/**
 * Discount calculation for the checkout flow.
 *
 * <h2>THIS VERSION IS DELIBERATELY BUGGY</h2>
 *
 * <p>This is the "before" version of the file, representing the code as
 * submitted in Pull Request #425, before the Generator agent's review.
 * It contains exactly the three issues described in
 * {@code generator/prompt.md}'s worked example and reproduced in the
 * Generator agent's mock iteration-1 report:
 *
 * <ol>
 *   <li><b>Bug 1 — N+1 query (High, Performance):</b>
 *       {@code customer.getOrders().size()} forces Hibernate to load the
 *       entire lazy {@code orders} collection from the database simply to
 *       compute its size. Every checkout request for a customer with a
 *       large order history performs an unbounded read. The fix uses
 *       {@link com.example.checkout.repository.OrderRepository#countByCustomerId},
 *       a single {@code COUNT} query.</li>
 *
 *   <li><b>Bug 2 — Missing tier check (Critical, Bug):</b>
 *       {@link #calculateDiscount(Customer)} does not check
 *       {@code customer.getTier()} before awarding the discount. Any
 *       customer with more than 10 orders receives 10%, regardless of tier.
 *       The Review Contract states: "Discount applies ONLY to PREMIUM
 *       customers."</li>
 *
 *   <li><b>Bug 3 — No input validation (Critical, Bug):</b>
 *       {@link #applyDiscount(BigDecimal, BigDecimal)} performs no
 *       validation. A negative {@code discount} increases the price; a
 *       {@code discount} greater than {@link #MAX_DISCOUNT} silently
 *       exceeds the contractual 20% cap; a negative {@code price} is
 *       accepted without complaint.</li>
 * </ol>
 *
 * <p>The corrected implementation is
 * {@link com.example.checkout.service.DiscountServiceFixed}. The
 * application's controller
 * ({@link com.example.checkout.web.CheckoutController}) imports the
 * FIXED version; this class exists as the "before" artefact for the
 * Harness demo. Its bugs are asserted on directly by
 * {@code DiscountServiceBuggyTest}, which documents each incorrect
 * behaviour as a passing test so readers can see the bug execute rather
 * than take the Generator's prose on faith.
 */
@Service
public class DiscountService {

    /**
     * Minimum number of orders a customer must have placed before any
     * discount applies. (Business rule: above this threshold, not at it.)
     */
    static final int ORDER_THRESHOLD = 10;

    /**
     * 10% discount awarded to qualifying customers.
     */
    static final BigDecimal PREMIUM_DISCOUNT = new BigDecimal("0.10");

    /**
     * Maximum permissible discount fraction, per the Review Contract.
     * The buggy {@link #applyDiscount} never enforces this cap.
     */
    static final BigDecimal MAX_DISCOUNT = new BigDecimal("0.20");

    /**
     * Calculates the discount for a given customer.
     *
     * <p><b>Bug 2:</b> Does NOT check {@code customer.getTier()}. Any
     * customer with more than {@link #ORDER_THRESHOLD} orders gets the
     * discount, not just PREMIUM-tier customers.
     *
     * <p><b>Bug 1:</b> Calls {@code customer.getOrders().size()} to
     * determine order count, which triggers a full lazy-collection load.
     *
     * @param customer the customer at checkout
     * @return discount fraction in [0, 1); 0 if no discount applies
     */
    public BigDecimal calculateDiscount(Customer customer) {
        // BUG 1: loads the entire lazy orders collection
        // BUG 2: no tier check
        if (customer.getOrders().size() > ORDER_THRESHOLD) {
            return PREMIUM_DISCOUNT;
        }
        return BigDecimal.ZERO;
    }

    /**
     * Applies a discount fraction to a price.
     *
     * <p><b>Bug 3:</b> No validation whatsoever:
     * <ul>
     *   <li>A negative {@code discount} silently increases the price.</li>
     *   <li>A {@code discount} greater than {@link #MAX_DISCOUNT} silently
     *       exceeds the contractual cap.</li>
     *   <li>A negative {@code price} is accepted without complaint.</li>
     * </ul>
     *
     * @param price    original price (may be negative -- Bug 3)
     * @param discount discount fraction (may be negative or > 1 -- Bug 3)
     * @return discounted price
     */
    public BigDecimal applyDiscount(BigDecimal price, BigDecimal discount) {
        // BUG 3: no input validation
        return price.multiply(BigDecimal.ONE.subtract(discount));
    }
}
