package com.ecommerce.cartservice.event.outgoing;

import com.ecommerce.cartservice.model.Cart;
import java.util.List;
import java.util.UUID;

/** Events published on {@code carts.v1}, keyed by user ID. */
public final class CartEvents {

    /** The cart's contents changed. */
    public static final String CHANGED = "com.ecommerce.carts.CartChanged";

    private CartEvents() {}

    /**
     * Builds the snapshot of a saved cart.
     *
     * @param cart the cart after flush, so its revision is current
     * @return the payload
     */
    public static CartChanged snapshot(Cart cart) {
        return new CartChanged(cart.getUserId(), cart.getRevision(), cart.getItems().entrySet().stream()
                .map(entry -> new Item(entry.getKey(), entry.getValue())).toList());
    }

    /**
     * The full contents of a cart after a change. Consumers keep the highest revision.
     *
     * @param userId the cart's owner
     * @param revision increases with every change; checkout names the revision it bought
     * @param items products and quantities, ordered by product ID
     */
    public record CartChanged(UUID userId, long revision, List<Item> items) {}

    /**
     * One cart line.
     *
     * @param productId product ID
     * @param quantity quantity
     */
    public record Item(UUID productId, int quantity) {}
}
