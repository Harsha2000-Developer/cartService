package com.ecommerce.cartservice.domain;

import com.ecommerce.cartservice.persistence.KnownProductRepository;
import com.ecommerce.cartservice.persistence.KnownUserRepository;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Keeps the local copies of users and products in step with their events. */
@Service
public class DirectoryService {

    private final KnownUserRepository users;
    private final KnownProductRepository products;

    /**
     * Creates the service.
     *
     * @param users users with a profile
     * @param products product copies
     */
    public DirectoryService(KnownUserRepository users, KnownProductRepository products) {
        this.users = users;
        this.products = products;
    }

    /**
     * Records that a user has a profile, or updates their name.
     *
     * @param userId user ID
     * @param name display name
     */
    @Transactional
    public void upsertUser(UUID userId, String name) {
        users.findById(userId).ifPresentOrElse(user -> user.rename(name),
                () -> users.save(new KnownUser(userId, name)));
    }

    /**
     * Applies a product snapshot; older revisions are ignored.
     *
     * @param productId product ID
     * @param name display name
     * @param price unit price
     * @param active whether it is on sale
     * @param revision snapshot revision
     */
    @Transactional
    public void applyProduct(UUID productId, String name, BigDecimal price, boolean active, long revision) {
        products.findById(productId).ifPresentOrElse(product -> product.apply(name, price, active, revision),
                () -> products.save(new KnownProduct(productId, name, price, active, revision)));
    }
}
