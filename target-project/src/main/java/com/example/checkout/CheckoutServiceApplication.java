package com.example.checkout;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot 4.x / Java 21 entry point for the checkout-service.
 *
 * <p>This class is excluded from JaCoCo coverage collection (see
 * {@code target-project/pom.xml} — there is no JaCoCo exclude configuration
 * needed here because Spring Boot's JaCoCo integration excludes
 * {@code *Application.class} by default in the starter-parent's
 * pre-configured properties). If you have configured explicit excludes,
 * add {@code com/example/checkout/CheckoutServiceApplication.class}.
 */
@SpringBootApplication
public class CheckoutServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(CheckoutServiceApplication.class, args);
    }
}
