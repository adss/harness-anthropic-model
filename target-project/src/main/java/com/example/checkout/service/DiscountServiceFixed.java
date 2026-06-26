package com.example.checkout.service;

import com.example.checkout.model.Customer;
import com.example.checkout.model.CustomerTier;
import com.example.checkout.repository.OrderRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Discount calculation for the checkout flow — corrected implementation.
 *
 * <p>This is the version that ships, as injected into
 * {@link com.example.checkout.web.CheckoutController}. It addresses all
 * three findings from the Generator agent's iteration-1 review of
 * {@link DiscountService}:
 *
 * <ul>
 *   <li><b>Finding 1 (was High/Performance) — RESOLVED:</b>
 *       Order count is now obtained via
 *       {@link OrderRepository#countByCustomerId}, a single
 *       {@code SELECT COUNT(*)} query. No collection is materialised;
 *       no lazy load is triggered.</li>
 *
 *   <li><b>Finding 2 (was Critical/Bug) — RESOLVED:</b>
 *       {@link #calculateDiscount(Customer)} checks
 *       {@code CustomerTier.PREMIUM} FIRST and returns
 *       {@link BigDecimal#ZERO} immediately for non-premium customers,
 *       before the order-count query.</li>
 *
 *   <li><b>Finding 3 (was Critical/Bug) — RESOLVED:</b>
 *       {@link #applyDiscount(BigDecimal, BigDecimal)} validates
 *       {@code price >= 0}, {@code discount >= 0}, and
 *       {@code discount <= MAX_DISCOUNT}, throwing
 *       {@link IllegalArgumentException} with a descriptive message
 *       when any condition is violated.</li>
 * </ul>
 *
 * <p>Generator iteration 2 also raises one Low/Standards finding: the three
 * error messages in {@link #applyDiscount} should use a consistent phrasing
 * convention. This is addressed by the uniform
 * {@code "<subject> must <constraint>"} pattern used in all three messages
 * below.
 */
@Service("discountServiceFixed")
public class DiscountServiceFixed {

    /**
     * Minimum order count threshold, above which PREMIUM customers qualify
     * for the discount.
     */
    public static final int ORDER_THRESHOLD = 10;

    /**
     * Standard discount fraction for qualifying PREMIUM customers (10%).
     */
    public static final BigDecimal PREMIUM_DISCOUNT = new BigDecimal("0.10");

    /**
     * Maximum discount fraction permitted by the Review Contract (20%).
     * Enforced both in {@link #calculateDiscount} (via {@link Math#min})
     * and in {@link #applyDiscount}'s validation.
     */
    public static final BigDecimal MAX_DISCOUNT = new BigDecimal("0.20");

    private final OrderRepository orderRepository;

    public DiscountServiceFixed(OrderRepository orderRepository) {
        this.orderRepository = orderRepository;
    }

    /**
     * Calculates the discount fraction for a given customer.
     *
     * <p>Business rules (per the Review Contract):
     * <ul>
     *   <li>Only {@link CustomerTier#PREMIUM} customers are eligible.</li>
     *   <li>Eligible customers with more than {@link #ORDER_THRESHOLD}
     *       orders receive {@link #PREMIUM_DISCOUNT} (10%).</li>
     *   <li>The result is always capped at {@link #MAX_DISCOUNT}.</li>
     * </ul>
     *
     * @param customer the customer at checkout; must not be null
     * @return discount fraction in [0, {@link #MAX_DISCOUNT}]; never null
     * @throws NullPointerException if {@code customer} is null
     */
    public BigDecimal calculateDiscount(Customer customer) {
        Objects.requireNonNull(customer, "customer must not be null");

        if (customer.getTier() != CustomerTier.PREMIUM) {
            return BigDecimal.ZERO;
        }

        long orderCount = orderRepository.countByCustomerId(customer.getId());

        if (orderCount > ORDER_THRESHOLD) {
            // Take the minimum explicitly so a future change to
            // PREMIUM_DISCOUNT cannot silently exceed MAX_DISCOUNT.
            return PREMIUM_DISCOUNT.min(MAX_DISCOUNT);
        }

        return BigDecimal.ZERO;
    }

    /**
     * Applies a discount fraction to a price.
     *
     * @param price    the original price; must not be null or negative
     * @param discount the discount fraction; must be in
     *                 [0, {@link #MAX_DISCOUNT}]
     * @return discounted price (price × (1 − discount)); never null
     * @throws NullPointerException     if either argument is null
     * @throws IllegalArgumentException if {@code price} is negative, or
     *                                  {@code discount} is negative or
     *                                  exceeds {@link #MAX_DISCOUNT}
     */
    public BigDecimal applyDiscount(BigDecimal price, BigDecimal discount) {
        Objects.requireNonNull(price, "price must not be null");
        Objects.requireNonNull(discount, "discount must not be null");

        if (price.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(
                    "price must not be negative, got: " + price);
        }
        if (discount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(
                    "discount must not be negative, got: " + discount);
        }
        if (discount.compareTo(MAX_DISCOUNT) > 0) {
            throw new IllegalArgumentException(
                    "discount must not exceed " + MAX_DISCOUNT + ", got: " + discount);
        }

        return price.multiply(BigDecimal.ONE.subtract(discount));
    }
}
