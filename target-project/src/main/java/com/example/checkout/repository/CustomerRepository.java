package com.example.checkout.repository;

import com.example.checkout.model.Customer;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Standard Spring Data JPA repository for {@link Customer}.
 *
 * <p>No custom query methods are needed here -- the order-count query lives
 * on {@link OrderRepository#countByCustomerId}, which is what
 * {@link com.example.checkout.service.DiscountService} (fixed version)
 * calls.
 */
public interface CustomerRepository extends JpaRepository<Customer, Long> {
}
