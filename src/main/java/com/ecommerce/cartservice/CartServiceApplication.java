package com.ecommerce.cartservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point of the cart service.
 *
 * <p>The service owns shopping carts. It keeps local copies of users ({@code users.v1}) and
 * products ({@code products.v1}), publishes every cart change on {@code carts.v1} for checkout, and
 * empties a cart when its order is confirmed ({@code orders.v1}).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class CartServiceApplication {

    /**
     * Starts the application.
     *
     * @param args command line arguments passed to Spring Boot
     */
    public static void main(String[] args) {
        SpringApplication.run(CartServiceApplication.class, args);
    }
}
