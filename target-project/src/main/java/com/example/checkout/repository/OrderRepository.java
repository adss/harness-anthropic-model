package com.example.checkout.repository;

import com.example.checkout.model.Order;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository for {@link Order} entities.
 *
 * <p>{@link #countByCustomerId(Long)} is the method that the FIXED
 * {@link com.example.checkout.service.DiscountService} calls. Spring Data
 * JPA derives the query automatically from the method name:
 * {@code SELECT COUNT(*) FROM orders WHERE customer_id = :customerId}.
 *
 * <p>This is a single, cheap SQL query that never materialises any
 * {@link Order} entity into memory, in contrast to the BUGGY version's
 * {@code customer.getOrders().size()}, which forces Hibernate to load
 * the entire lazy collection (N+1 / unbounded-read pattern -- see
 * Generator agent's Finding 1).
 */
public interface OrderRepository extends JpaRepository<Order, Long> {

    /**
     * Returns the number of orders belonging to the given customer.
     *
     * <p>Spring Data derives: {@code SELECT COUNT(o) FROM Order o
     * WHERE o.customer.id = :customerId}.
     *
     * @param customerId the {@link com.example.checkout.model.Customer} id
     * @return order count; 0 if the customer has no orders or does not exist
     */
    long countByCustomerId(Long customerId);
}
