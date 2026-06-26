package com.example.checkout.web;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for {@link CheckoutController} using Spring Boot's
 * full application context with an in-memory H2 database.
 *
 * <p>Covers the Review Contract's "Integration Tests" requirement:
 * <ul>
 *   <li>Checkout endpoint returns the discounted total for a PREMIUM
 *       customer with sufficient orders.</li>
 *   <li>Checkout endpoint returns the full price for a STANDARD
 *       customer (no discount, even with many orders).</li>
 *   <li>Authentication (missing/invalid header) returns 401.</li>
 *   <li>Authorisation (BOLA/IDOR check) returns 403 when the
 *       authenticated customer ID does not match the path ID.</li>
 *   <li>Non-existent customer returns 404.</li>
 * </ul>
 *
 * <p>Customer IDs 1-4 are seeded by
 * {@link com.example.checkout.config.TestDataInitialiser}:
 * <ul>
 *   <li>1 — Jane Premium (PREMIUM, 12 orders) → eligible for 10%</li>
 *   <li>2 — John Standard (STANDARD, 15 orders) → not eligible</li>
 *   <li>3 — Priya NewPremium (PREMIUM, 3 orders) → eligible tier but
 *       below threshold</li>
 *   <li>4 — Alex Enterprise (ENTERPRISE, 0 orders) → not eligible</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
class CheckoutControllerTest {

    @Autowired
    private MockMvc mockMvc;

    // ----------------------------------------------------------------
    // Authentication
    // ----------------------------------------------------------------

    @Test
    @DisplayName("returns 401 when x-customer-id header is missing")
    void missingHeaderReturns401() throws Exception {
        mockMvc.perform(get("/checkout/1").accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("returns 401 when x-customer-id header is blank")
    void blankHeaderReturns401() throws Exception {
        mockMvc.perform(get("/checkout/1")
                        .header("x-customer-id", "   ")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("returns 401 when x-customer-id is non-numeric")
    void nonNumericHeaderReturns401() throws Exception {
        mockMvc.perform(get("/checkout/1")
                        .header("x-customer-id", "not-a-number")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isUnauthorized());
    }

    // ----------------------------------------------------------------
    // Authorisation (BOLA / IDOR)
    // ----------------------------------------------------------------

    @Test
    @DisplayName("returns 403 when authenticated customer ID does not match path ID")
    void mismatchedIdsReturn403() throws Exception {
        mockMvc.perform(get("/checkout/2")
                        .header("x-customer-id", "1") // customer 1 trying to access customer 2
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden());
    }

    // ----------------------------------------------------------------
    // Resource existence
    // ----------------------------------------------------------------

    @Test
    @DisplayName("returns 404 for a customer that does not exist")
    void unknownCustomerReturns404() throws Exception {
        mockMvc.perform(get("/checkout/999")
                        .header("x-customer-id", "999")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isNotFound());
    }

    // ----------------------------------------------------------------
    // Discount logic (happy path)
    // ----------------------------------------------------------------

    @Test
    @DisplayName("PREMIUM customer with 12 orders receives 10% discount")
    void premiumCustomerAboveThresholdGetsDiscount() throws Exception {
        mockMvc.perform(get("/checkout/1")
                        .header("x-customer-id", "1")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value(1))
                .andExpect(jsonPath("$.tier").value("PREMIUM"))
                .andExpect(jsonPath("$.originalPrice").value(100.00))
                .andExpect(jsonPath("$.discount").value(0.10))
                .andExpect(jsonPath("$.discountedPrice").value(90.00));
    }

    @Test
    @DisplayName("STANDARD customer with 15 orders receives no discount (Bug 2 regression)")
    void standardCustomerWithManyOrdersGetsNoDiscount() throws Exception {
        mockMvc.perform(get("/checkout/2")
                        .header("x-customer-id", "2")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("STANDARD"))
                .andExpect(jsonPath("$.discount").value(0.00))
                .andExpect(jsonPath("$.discountedPrice").value(100.00));
    }

    @Test
    @DisplayName("PREMIUM customer with only 3 orders receives no discount")
    void premiumCustomerBelowThresholdGetsNoDiscount() throws Exception {
        mockMvc.perform(get("/checkout/3")
                        .header("x-customer-id", "3")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tier").value("PREMIUM"))
                .andExpect(jsonPath("$.discount").value(0.00))
                .andExpect(jsonPath("$.discountedPrice").value(100.00));
    }

    @Test
    @DisplayName("discountedPrice is never negative for any seeded customer")
    void discountedPriceNeverNegative() throws Exception {
        for (long id = 1; id <= 4; id++) {
            mockMvc.perform(get("/checkout/" + id)
                            .header("x-customer-id", String.valueOf(id))
                            .accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.discountedPrice").value(
                            org.hamcrest.Matchers.greaterThanOrEqualTo(0.0)));
        }
    }

    // ----------------------------------------------------------------
    // Health probe
    // ----------------------------------------------------------------

    @Test
    @DisplayName("health endpoint returns 200 ok")
    void healthEndpointReturns200() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk());
    }
}
