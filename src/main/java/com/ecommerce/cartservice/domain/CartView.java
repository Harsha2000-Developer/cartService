package com.ecommerce.cartservice.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A cart with current product names and prices. Prices are indicative: checkout prices the order
 * again from the catalog when it is placed.
 *
 * @param userId the owner
 * @param revision the cart's revision
 * @param lines the lines, ordered by product ID
 * @param total sum of available lines in USD
 * @param updatedAt last change, or {@code null}
 */
public record CartView(UUID userId, long revision, List<Line> lines, BigDecimal total, Instant updatedAt) {

    /**
     * One line.
     *
     * @param productId product ID
     * @param name product name, or {@code null} if unknown
     * @param unitPrice unit price, or {@code null} if unknown
     * @param quantity quantity
     * @param lineTotal unit price times quantity, or {@code null} if unknown
     * @param available whether the product can still be bought
     */
    public record Line(UUID productId, String name, BigDecimal unitPrice, int quantity, BigDecimal lineTotal,
            boolean available) {}
}
