package com.example.checkout.service;

import com.example.checkout.model.Customer;
import com.example.checkout.model.CustomerTier;
import com.example.checkout.model.Order;
import com.example.checkout.model.OrderStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Documents the incorrect behaviour of the BUGGY
 * {@link DiscountService} — the version as submitted in PR #425,
 * before the Generator agent's review.
 *
 * <p>Every {@code @Test} here <em>passes</em>, by design. Each test name
 * states the INCORRECT behaviour it demonstrates and cross-references the
 * corresponding Generator Finding, so a reviewer can see the bug execute
 * rather than take the Generator's prose on faith. No Spring context is
 * needed — {@link DiscountService} is a plain Spring {@code @Service} with
 * no injected dependencies in the buggy version (the N+1 is committed via
 * {@code customer.getOrders().size()}, which reads from the in-memory
 * {@code List} populated in the test setup).
 */
class DiscountServiceBuggyTest {

    private final DiscountService service = new DiscountService();

    private Customer makeCustomer(CustomerTier tier, int orderCount) {
        Customer c = new Customer("Test Customer", tier);
        for (int i = 0; i < orderCount; i++) {
            c.getOrders().add(new Order(c,
                    new BigDecimal("10.00"), OrderStatus.DELIVERED));
        }
        return c;
    }

    @Test
    @DisplayName("[Finding 2, Critical] INCORRECTLY grants discount to a STANDARD customer with many orders")
    void standardCustomerWithManyOrdersIncorrectlyGetsDiscount() {
        Customer john = makeCustomer(CustomerTier.STANDARD, 15);

        BigDecimal discount = service.calculateDiscount(john);

        // This is WRONG: the Review Contract says only PREMIUM customers
        // should receive a non-zero discount. John is STANDARD.
        assertThat(discount).isEqualByComparingTo("0.10");
    }

    @Test
    @DisplayName("[Finding 1, High] calculates order count via getOrders().size() — full collection load")
    void orderCountViaCollectionSizeNotRepositoryQuery() {
        // In this unit test, orders are in an in-memory List.
        // In production with Hibernate + @OneToMany(fetch=LAZY), calling
        // getOrders() triggers a SELECT * FROM orders WHERE customer_id=?
        // loading ALL order records just to call .size() on the result.
        // The fixed version calls orderRepository.countByCustomerId(),
        // a single SELECT COUNT(*) query.
        Customer janePremium = makeCustomer(CustomerTier.PREMIUM, 12);

        // The buggy implementation reads .size() from the orders list.
        assertThat(janePremium.getOrders()).hasSize(12);
        assertThat(service.calculateDiscount(janePremium))
                .isEqualByComparingTo("0.10");
    }

    @Test
    @DisplayName("[Finding 3, Critical] INCORRECTLY increases price for a negative discount")
    void negativeDiscountSilentlyIncreasesPrice() {
        BigDecimal result = service.applyDiscount(
                new BigDecimal("100.00"), new BigDecimal("-0.50"));

        // price × (1 − (−0.50)) = 100 × 1.50 = 150.00
        // A "discount" of −50% makes the customer pay MORE.
        assertThat(result).isEqualByComparingTo("150.00");
    }

    @Test
    @DisplayName("[Finding 3, Critical] INCORRECTLY produces negative price for discount > 1")
    void discountAboveOneProducesNegativePrice() {
        BigDecimal result = service.applyDiscount(
                new BigDecimal("100.00"), new BigDecimal("1.50"));

        // price × (1 − 1.50) = 100 × (−0.50) = −50.00
        // The customer would effectively be paid to make this purchase.
        assertThat(result).isEqualByComparingTo("-50.00");
    }

    @Test
    @DisplayName("[Finding 3, Critical] silently accepts a negative price without complaint")
    void negativePriceIsAcceptedWithoutValidation() {
        // No exception — the buggy service does not validate price.
        BigDecimal result = service.applyDiscount(
                new BigDecimal("-10.00"), new BigDecimal("0.10"));

        assertThat(result).isEqualByComparingTo("-9.00");
    }
}
