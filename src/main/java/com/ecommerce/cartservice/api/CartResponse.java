package com.ecommerce.cartservice.api;

import com.ecommerce.cartservice.domain.CartView;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A cart as returned by the API.
 *
 * @param userId the owner
 * @param revision changes with every update; checkout records it
 * @param items the lines
 * @param total sum of available lines in USD (indicative; checkout prices the order again)
 * @param updatedAt last change
 */
@Schema(name = "Cart")
public record CartResponse(UUID userId, long revision, List<CartView.Line> items, BigDecimal total, Instant updatedAt) {

    /**
     * Maps the domain view.
     *
     * @param view the cart view
     * @return the response body
     */
    public static CartResponse from(CartView view) {
        return new CartResponse(view.userId(), view.revision(), view.lines(), view.total(), view.updatedAt());
    }
}
