package com.example.checkout.model;

/**
 * Customer loyalty tier.
 *
 * <p>Mirrors {@code CustomerTier} from the Node rebuild's
 * {@code src/models/customer.ts}. Only {@link #PREMIUM} customers are
 * eligible for the checkout discount -- see
 * {@link com.example.checkout.service.DiscountService}.
 */
public enum CustomerTier {
    STANDARD,
    PREMIUM,
    ENTERPRISE
}
