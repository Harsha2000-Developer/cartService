package com.ecommerce.cartservice.event.incoming;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.UUID;

/** Events this service consumes, with the rules they must meet. Unknown fields are ignored. */
public final class IncomingEventPayloads {

    /** A profile was created. */
    public static final String USER_REGISTERED = "com.ecommerce.users.UserRegistered";
    /** A profile changed. */
    public static final String USER_UPDATED = "com.ecommerce.users.UserUpdated";
    /** A product was added. */
    public static final String PRODUCT_CREATED = "com.ecommerce.products.ProductCreated";
    /** A product changed. */
    public static final String PRODUCT_UPDATED = "com.ecommerce.products.ProductUpdated";
    /** An order was paid and confirmed. */
    public static final String ORDER_CONFIRMED = "com.ecommerce.orders.OrderConfirmed";

    private IncomingEventPayloads() {}

    /**
     * User profile event data.
     *
     * @param userId user ID
     * @param name display name
     */
    public record UserProfile(@NotNull UUID userId, @NotBlank @Size(max = 120) String name) {}

    /**
     * Product snapshot.
     *
     * @param productId product ID
     * @param name display name
     * @param price unit price in USD
     * @param active whether it is on sale
     * @param revision snapshot revision
     */
    public record ProductSnapshot(@NotNull UUID productId, @NotBlank @Size(max = 160) String name,
            @NotNull @DecimalMin("0.01") BigDecimal price, @NotNull Boolean active, @NotNull @PositiveOrZero Long revision) {}

    /**
     * The part of an order confirmation the cart needs.
     *
     * @param orderId the order
     * @param customerId the cart's owner
     * @param cartRevision the cart revision the order was placed from
     */
    public record OrderConfirmed(@NotNull UUID orderId, @NotNull UUID customerId, @NotNull @PositiveOrZero Long cartRevision) {}
}
