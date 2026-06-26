package com.example.checkout.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import jakarta.validation.constraints.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * A customer of the checkout service.
 *
 * <p>Mirrors {@code Customer} from the Node rebuild's
 * {@code src/models/customer.ts}, including the SAME deliberate trap: the
 * {@link #orders} relation is {@link FetchType#LAZY} (JPA's default for
 * {@code @OneToMany} -- stated explicitly here for clarity, not because the
 * default would otherwise differ).
 *
 * <p><b>The bug this enables:</b> {@code customer.getOrders().size()} forces
 * Hibernate to initialise the entire lazy collection -- i.e. SELECT every
 * {@link Order} row for this customer -- merely to compute a count. The
 * buggy {@code DiscountService} (see
 * {@link com.example.checkout.service.DiscountService}) does exactly this.
 * The fix uses {@link com.example.checkout.repository.OrderRepository#countByCustomerId},
 * a single {@code SELECT COUNT(*)} query that never materialises
 * {@link Order} entities at all.
 */
@Entity
@Table(name = "customers")
public class Customer {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotNull
    @Column(nullable = false)
    private String name;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private CustomerTier tier;

    @OneToMany(mappedBy = "customer", fetch = FetchType.LAZY)
    private List<Order> orders = new ArrayList<>();

    protected Customer() {
        // Required by JPA.
    }

    public Customer(String name, CustomerTier tier) {
        this.name = name;
        this.tier = tier;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public CustomerTier getTier() {
        return tier;
    }

    public List<Order> getOrders() {
        return orders;
    }
}
