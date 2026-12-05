package com.ecommerce.cartservice;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "carts")
class CartEntity implements Persistable<UUID> {
    @Id
    @Column(name = "user_id")
    private UUID userId;
    @Column(nullable = false)
    private UUID revision;
    @ElementCollection
    @CollectionTable(name = "cart_items", joinColumns = @JoinColumn(name = "user_id"))
    @MapKeyColumn(name = "product_id")
    @Column(name = "quantity", nullable = false)
    private Map<UUID, Integer> items = new HashMap<>();

    @Transient
    private boolean newEntity = true;

    protected CartEntity() {}

    CartEntity(UUID userId) {
        this.userId = userId;
        revise();
    }

    UUID revision() {
        return revision;
    }

    void setItem(UUID productId, int quantity) {
        revise();
        items.put(productId, quantity);
    }

    void removeItem(UUID productId) {
        revise();
        items.remove(productId);
    }

    void clear() {
        revise();
        items.clear();
    }

    Map<UUID, Integer> items() {
        return items;
    }

    private void revise() {
        revision = UUID.randomUUID();
    }

    @Override
    public UUID getId() {
        return userId;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @PostLoad
    @PostPersist
    void markPersisted() {
        newEntity = false;
    }
}
