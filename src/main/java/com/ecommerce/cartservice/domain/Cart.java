package com.ecommerce.cartservice.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * A user's shopping cart: products and quantities. Its ID is the user ID. {@code revision} goes up
 * with every change; checkout records the revision it bought so only that exact cart is emptied.
 */
@Entity
@Table(name = "carts")
public class Cart {

    /** Most distinct products a cart may hold. */
    public static final int MAX_LINES = 50;

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "cart_items", joinColumns = @JoinColumn(name = "user_id"))
    @MapKeyColumn(name = "product_id")
    @Column(name = "quantity", nullable = false)
    private Map<UUID, Integer> items = new TreeMap<>();

    @Version
    @Column(name = "revision", nullable = false)
    private long revision;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Required by JPA. */
    protected Cart() {}

    /**
     * An empty cart that is not stored yet.
     *
     * @param userId the owner
     */
    public Cart(UUID userId) {
        this.userId = userId;
    }

    /**
     * Sets a product's quantity, adding the line if needed.
     *
     * @param productId product ID
     * @param quantity new quantity, at least 1
     * @throws ConflictException if the cart already has {@value #MAX_LINES} other products
     */
    public void setItem(UUID productId, int quantity) {
        if (!items.containsKey(productId) && items.size() >= MAX_LINES) {
            throw new ConflictException("CART_FULL", "A cart can hold at most " + MAX_LINES + " products");
        }
        items.put(productId, quantity);
    }

    /**
     * Removes a product.
     *
     * @param productId product ID
     * @return whether it was in the cart
     */
    public boolean removeItem(UUID productId) {
        return items.remove(productId) != null;
    }

    /**
     * Empties the cart.
     *
     * @return whether anything was removed
     */
    public boolean clear() {
        boolean changed = !items.isEmpty();
        items.clear();
        return changed;
    }

    /** @return the owner's user ID */
    public UUID getUserId() {
        return userId;
    }

    /** @return products and quantities ordered by product ID */
    public SortedMap<UUID, Integer> getItems() {
        return new TreeMap<>(items);
    }

    /** @return the revision; 0 for an empty cart that was never stored */
    public long getRevision() {
        return revision;
    }

    /** @return when it last changed, or {@code null} if never stored */
    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
