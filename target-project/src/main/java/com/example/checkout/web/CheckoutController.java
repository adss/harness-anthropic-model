package com.example.checkout.web;

import com.example.checkout.model.Customer;
import com.example.checkout.repository.CustomerRepository;
import com.example.checkout.service.DiscountServiceFixed;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;

/**
 * REST controller for the checkout endpoint.
 *
 * <p>Uses {@link DiscountServiceFixed} (the corrected implementation) so the
 * running application behaves correctly. {@link com.example.checkout.service.DiscountService}
 * (the buggy version) exists only as the "before" artefact reviewed by the
 * Generator agent.
 *
 * <h2>Security note (Generator/Security review — addressed)</h2>
 *
 * <p>The {@code x-customer-id} request header is used as a stand-in for
 * the authenticated principal's ID. In a real application this would be
 * extracted from a validated JWT claim or session. This demo uses a header
 * to keep the implementation framework-free without importing Spring
 * Security.
 *
 * <p>The controller explicitly checks that the authenticated customer ID
 * (from the header) matches the {@code customerId} in the URL path. Without
 * this check, any authenticated user could retrieve another customer's
 * checkout summary by changing the ID in the URL — a Broken Object Level
 * Authorisation (BOLA/IDOR) vulnerability, OWASP A01.
 */
@RestController
public class CheckoutController {

    /** Fixed demo catalogue price. In production this comes from the basket. */
    private static final BigDecimal CATALOGUE_PRICE = new BigDecimal("100.00");

    private final CustomerRepository customerRepository;
    private final DiscountServiceFixed discountService;

    public CheckoutController(
            CustomerRepository customerRepository,
            DiscountServiceFixed discountService) {
        this.customerRepository = customerRepository;
        this.discountService = discountService;
    }

    /**
     * Returns a checkout summary for the given customer, including the
     * applicable discount and final price.
     *
     * @param customerId      the customer whose checkout summary is requested
     * @param authenticatedId the ID of the currently authenticated customer,
     *                        taken from the {@code x-customer-id} header
     *                        (validates that the caller is requesting their
     *                        OWN checkout -- prevents IDOR)
     * @return {@link CheckoutResponse} on success
     * @throws ResponseStatusException 401 if the header is missing or blank
     * @throws ResponseStatusException 403 if the header ID does not match
     *                                 the path ID
     * @throws ResponseStatusException 404 if the customer does not exist
     */
    @GetMapping("/checkout/{customerId}")
    public ResponseEntity<CheckoutResponse> getCheckout(
            @PathVariable Long customerId,
            @RequestHeader(value = "x-customer-id", required = false) String authenticatedId) {

        // Authentication gate
        if (authenticatedId == null || authenticatedId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                    "Missing x-customer-id header");
        }

        long authId;
        try {
            authId = Long.parseLong(authenticatedId.trim());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,
                    "x-customer-id header must be a numeric ID");
        }

        // Authorisation gate (BOLA/IDOR check)
        if (authId != customerId) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Forbidden: authenticated customer does not match requested customer");
        }

        Customer customer = customerRepository.findById(customerId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Customer not found: " + customerId));

        BigDecimal discount = discountService.calculateDiscount(customer);
        BigDecimal discountedPrice = discountService.applyDiscount(CATALOGUE_PRICE, discount);

        return ResponseEntity.ok(new CheckoutResponse(
                customer.getId(),
                customer.getTier().name(),
                CATALOGUE_PRICE,
                discount,
                discountedPrice
        ));
    }

    /** Health probe for load balancers / readiness checks. */
    @GetMapping("/health")
    public ResponseEntity<String> health() {
        return ResponseEntity.ok("ok");
    }
}
