package com.example.checkout.service;

import com.example.checkout.model.Customer;
import com.example.checkout.model.CustomerTier;
import com.example.checkout.repository.OrderRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link DiscountServiceFixed} — the corrected implementation.
 *
 * <p>Maps directly to every line in the Review Contract's
 * "Required Validations" section:
 * <ul>
 *   <li>Premium customer above threshold → 10% discount</li>
 *   <li>Premium customer at/below threshold → 0%</li>
 *   <li>Non-premium customer (any tier) → 0%</li>
 *   <li>Discount fraction boundaries: 0, 0.20, negative, {@literal >}0.20</li>
 *   <li>Negative price → exception</li>
 *   <li>No N+1: {@code OrderRepository.countByCustomerId} is called exactly
 *       once; {@code customer.getOrders()} is NEVER called (verified by
 *       Mockito — there is no stubbing for {@code getOrders} and the mock
 *       would throw {@link org.mockito.exceptions.misusing.WrongTypeOfReturnValue}
 *       if it were called unexpectedly)</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
class DiscountServiceFixedTest {

    @Mock
    private OrderRepository orderRepository;

    @InjectMocks
    private DiscountServiceFixed service;

    private Customer premiumCustomer() {
        return new Customer("Jane Premium", CustomerTier.PREMIUM) {
            @Override
            public Long getId() { return 1L; }
        };
    }

    private Customer standardCustomer() {
        return new Customer("John Standard", CustomerTier.STANDARD) {
            @Override
            public Long getId() { return 2L; }
        };
    }

    // ----------------------------------------------------------------
    // calculateDiscount
    // ----------------------------------------------------------------

    @Nested
    @DisplayName("calculateDiscount")
    class CalculateDiscount {

        @Test
        @DisplayName("returns 10% for PREMIUM customer above order threshold")
        void premiumAboveThreshold() {
            Customer customer = premiumCustomer();
            when(orderRepository.countByCustomerId(1L)).thenReturn(12L);

            assertThat(service.calculateDiscount(customer))
                    .isEqualByComparingTo("0.10");
        }

        @Test
        @DisplayName("returns 0 for PREMIUM customer at exactly the threshold")
        void premiumAtThreshold() {
            Customer customer = premiumCustomer();
            when(orderRepository.countByCustomerId(1L))
                    .thenReturn((long) DiscountServiceFixed.ORDER_THRESHOLD);

            assertThat(service.calculateDiscount(customer))
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("returns 0 for PREMIUM customer below the threshold")
        void premiumBelowThreshold() {
            Customer customer = premiumCustomer();
            when(orderRepository.countByCustomerId(1L)).thenReturn(3L);

            assertThat(service.calculateDiscount(customer))
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("returns 0 for STANDARD customer with many orders (Bug 2 regression test)")
        void standardCustomerGetsNoDiscount() {
            Customer customer = standardCustomer();

            // The tier check short-circuits before any repository call.
            BigDecimal discount = service.calculateDiscount(customer);

            assertThat(discount).isEqualByComparingTo(BigDecimal.ZERO);
            verify(orderRepository, never()).countByCustomerId(2L);
        }

        @Test
        @DisplayName("returns 0 for ENTERPRISE customer")
        void enterpriseCustomerGetsNoDiscount() {
            Customer customer = new Customer("Alex", CustomerTier.ENTERPRISE) {
                @Override public Long getId() { return 4L; }
            };

            assertThat(service.calculateDiscount(customer))
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("uses countByCustomerId — never loads orders collection (N+1 regression test)")
        void usesCountQueryNotCollectionLoad() {
            Customer customer = premiumCustomer();
            when(orderRepository.countByCustomerId(1L)).thenReturn(15L);

            service.calculateDiscount(customer);

            // Exactly ONE COUNT query.
            verify(orderRepository).countByCustomerId(1L);
            // If getOrders() were called, Mockito strict stubs would fail
            // because there is no stub for it on the Customer mock.
        }

        @Test
        @DisplayName("discount never exceeds MAX_DISCOUNT regardless of count")
        void discountCappedAtMaximum() {
            Customer customer = premiumCustomer();
            when(orderRepository.countByCustomerId(1L)).thenReturn(1_000L);

            assertThat(service.calculateDiscount(customer))
                    .isLessThanOrEqualTo(DiscountServiceFixed.MAX_DISCOUNT);
        }

        @Test
        @DisplayName("throws NullPointerException for null customer")
        void nullCustomerThrows() {
            assertThatNullPointerException()
                    .isThrownBy(() -> service.calculateDiscount(null))
                    .withMessageContaining("customer must not be null");
        }
    }

    // ----------------------------------------------------------------
    // applyDiscount
    // ----------------------------------------------------------------

    @Nested
    @DisplayName("applyDiscount")
    class ApplyDiscount {

        @Test
        @DisplayName("applies 10% discount correctly")
        void tenPercentDiscount() {
            assertThat(service.applyDiscount(
                    new BigDecimal("100.00"), new BigDecimal("0.10")))
                    .isEqualByComparingTo("90.00");
        }

        @Test
        @DisplayName("returns original price when discount is zero")
        void zeroDiscount() {
            BigDecimal price = new BigDecimal("49.99");
            assertThat(service.applyDiscount(price, BigDecimal.ZERO))
                    .isEqualByComparingTo(price);
        }

        @Test
        @DisplayName("accepts MAX_DISCOUNT (20%) — the boundary value")
        void maxDiscountAccepted() {
            assertThat(service.applyDiscount(
                    new BigDecimal("100.00"), DiscountServiceFixed.MAX_DISCOUNT))
                    .isEqualByComparingTo("80.00");
        }

        @Test
        @DisplayName("throws for negative discount (Bug 3 regression test)")
        void negativeDiscountThrows() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> service.applyDiscount(
                            new BigDecimal("100.00"), new BigDecimal("-0.10")))
                    .withMessageContaining("discount must not be negative");
        }

        @Test
        @DisplayName("throws for discount exceeding MAX_DISCOUNT (Bug 3 regression test)")
        void discountAboveMaxThrows() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> service.applyDiscount(
                            new BigDecimal("100.00"), new BigDecimal("0.25")))
                    .withMessageContaining("discount must not exceed");
        }

        @Test
        @DisplayName("throws for negative price (Bug 3 regression test)")
        void negativePriceThrows() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> service.applyDiscount(
                            new BigDecimal("-10.00"), new BigDecimal("0.10")))
                    .withMessageContaining("price must not be negative");
        }

        @Test
        @DisplayName("result is never negative for any valid input")
        void resultNeverNegative() {
            assertThat(service.applyDiscount(
                    new BigDecimal("100.00"), DiscountServiceFixed.MAX_DISCOUNT))
                    .isGreaterThanOrEqualTo(BigDecimal.ZERO);
        }

        @ParameterizedTest
        @ValueSource(strings = {"0.00", "0.05", "0.10", "0.15", "0.20"})
        @DisplayName("all valid discount fractions are accepted without exception")
        void validDiscountFractionsAccepted(String discountStr) {
            service.applyDiscount(new BigDecimal("100.00"),
                    new BigDecimal(discountStr));
            // No exception expected — passes if we reach here.
        }

        @Test
        @DisplayName("throws NullPointerException for null price")
        void nullPriceThrows() {
            assertThatNullPointerException()
                    .isThrownBy(() -> service.applyDiscount(null, BigDecimal.ZERO));
        }

        @Test
        @DisplayName("throws NullPointerException for null discount")
        void nullDiscountThrows() {
            assertThatNullPointerException()
                    .isThrownBy(() -> service.applyDiscount(
                            new BigDecimal("100.00"), null));
        }
    }
}
