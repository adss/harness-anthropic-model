package com.example.checkout.config;

import com.example.checkout.model.Customer;
import com.example.checkout.model.CustomerTier;
import com.example.checkout.model.Order;
import com.example.checkout.model.OrderStatus;
import com.example.checkout.repository.CustomerRepository;
import com.example.checkout.repository.OrderRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * Seeds the in-memory H2 database with test customers and orders.
 *
 * <p>Seed data mirrors the Node rebuild's
 * {@code CustomerRepository} in-memory store:
 *
 * <ul>
 *   <li>Customer 1 — Jane Premium (PREMIUM, 12 orders → above threshold,
 *       eligible for 10% discount)</li>
 *   <li>Customer 2 — John Standard (STANDARD, 15 orders → above threshold
 *       in count, but NOT PREMIUM → no discount; this is Bug 2's observable
 *       incorrect behaviour: the buggy DiscountService would award him 10%)</li>
 *   <li>Customer 3 — Priya NewPremium (PREMIUM, 3 orders → below threshold
 *       → no discount)</li>
 *   <li>Customer 4 — Alex Enterprise (ENTERPRISE, 0 orders → no discount)</li>
 * </ul>
 *
 * <p>This runs on every application start, which for the test suite means
 * every {@code @SpringBootTest} context (once per context, cached by Spring's
 * test context framework). If tests need a blank slate they should use
 * {@code @Transactional} with rollback, or use
 * {@code @DirtiesContext(classMode = AFTER_EACH_TEST_METHOD)}.
 */
@Component
public class TestDataInitialiser implements ApplicationRunner {

    private final CustomerRepository customerRepository;
    private final OrderRepository orderRepository;

    public TestDataInitialiser(CustomerRepository customerRepository,
                               OrderRepository orderRepository) {
        this.customerRepository = customerRepository;
        this.orderRepository = orderRepository;
    }

    @Override
    public void run(ApplicationArguments args) {
        Customer janePremium = customerRepository.save(
                new Customer("Jane Premium", CustomerTier.PREMIUM));
        Customer johnStandard = customerRepository.save(
                new Customer("John Standard", CustomerTier.STANDARD));
        Customer priyaPremium = customerRepository.save(
                new Customer("Priya NewPremium", CustomerTier.PREMIUM));
        customerRepository.save(
                new Customer("Alex Enterprise", CustomerTier.ENTERPRISE));

        // Jane: 12 orders — above the 10-order threshold
        for (int i = 0; i < 12; i++) {
            orderRepository.save(new Order(janePremium,
                    new BigDecimal("49.99"), OrderStatus.DELIVERED));
        }

        // John: 15 orders — above threshold but STANDARD tier
        // (this is the data that makes Bug 2 observable)
        for (int i = 0; i < 15; i++) {
            orderRepository.save(new Order(johnStandard,
                    new BigDecimal("19.99"), OrderStatus.DELIVERED));
        }

        // Priya: 3 orders — PREMIUM but below threshold
        for (int i = 0; i < 3; i++) {
            orderRepository.save(new Order(priyaPremium,
                    new BigDecimal("99.50"), OrderStatus.DELIVERED));
        }
        // Alex: 0 orders
    }
}
