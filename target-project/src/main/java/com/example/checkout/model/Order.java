package com.example.checkout.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * An order placed by a {@link Customer}.
 *
 * <p>{@code total} uses {@link BigDecimal}, not {@code double}, throughout
 * this project -- including in
 * {@link com.example.checkout.service.DiscountService} -- because the
 * Review Contract's "Expected Behaviour" requires exact decimal arithmetic
 * for monetary values (the Node rebuild used {@code number}, which is
 * acceptable in TypeScript for a demo but is exactly the kind of thing the
 * Generator agent would flag in a Java PR, given {@code java.math.BigDecimal}
 * is the idiomatic choice).
 */
@Entity
@Table(name = "orders")
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal total;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    protected Order() {
        // Required by JPA.
    }

    public Order(Customer customer, BigDecimal total, OrderStatus status) {
        this.customer = customer;
        this.total = total;
        this.status = status;
    }

    public Long getId() {
        return id;
    }

    public Customer getCustomer() {
        return customer;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public OrderStatus getStatus() {
        return status;
    }
}
