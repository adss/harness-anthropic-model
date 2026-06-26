package com.example.checkout.web;

import java.math.BigDecimal;

/**
 * Response body for {@code GET /checkout/{customerId}}.
 *
 * <p>Uses a Java 21 {@code record} — idiomatic, immutable, zero-boilerplate.
 * Spring Boot's Jackson integration serialises records to JSON
 * automatically.
 *
 * @param customerId      the customer's ID
 * @param tier            the customer's tier (e.g. "PREMIUM")
 * @param originalPrice   catalogue price before any discount
 * @param discount        discount fraction applied (0.0–0.20)
 * @param discountedPrice final price after discount
 */
public record CheckoutResponse(
        Long customerId,
        String tier,
        BigDecimal originalPrice,
        BigDecimal discount,
        BigDecimal discountedPrice
) {
}
