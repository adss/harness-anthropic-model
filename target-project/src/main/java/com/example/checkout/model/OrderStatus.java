package com.example.checkout.model;

/**
 * Lifecycle status of an {@link Order}.
 *
 * <p>Only used for completeness of the domain model in this demo; no
 * business logic in {@link com.example.checkout.service.DiscountService}
 * depends on the status value -- order COUNT is what matters (see
 * {@link com.example.checkout.repository.OrderRepository#countByCustomerId}).
 */
public enum OrderStatus {
    PENDING,
    CONFIRMED,
    SHIPPED,
    DELIVERED,
    CANCELLED
}
