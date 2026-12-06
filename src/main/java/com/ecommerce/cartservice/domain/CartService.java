package com.ecommerce.cartservice.domain;

import com.ecommerce.cartservice.events.CartEvents;
import com.ecommerce.cartservice.events.OutboxWriter;
import com.ecommerce.cartservice.events.Topics;
import com.ecommerce.cartservice.persistence.CartRepository;
import com.ecommerce.cartservice.persistence.KnownProductRepository;
import com.ecommerce.cartservice.persistence.KnownUserRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Business rules for carts. Every change publishes the full cart on {@code carts.v1} through the
 * outbox, which is how checkout learns what to sell.
 */
@Service
public class CartService {

    private static final Logger log = LoggerFactory.getLogger(CartService.class);

    private final CartRepository carts;
    private final KnownUserRepository users;
    private final KnownProductRepository products;
    private final OutboxWriter outbox;

    /**
     * Creates the service.
     *
     * @param carts cart storage
     * @param users users with a profile
     * @param products product copies
     * @param outbox writes events in the caller's transaction
     */
    public CartService(CartRepository carts, KnownUserRepository users, KnownProductRepository products,
            OutboxWriter outbox) {
        this.carts = carts;
        this.users = users;
        this.products = products;
        this.outbox = outbox;
    }

    /**
     * Returns a user's cart with prices. A user who never added anything has an empty cart.
     *
     * @param userId the owner
     * @return the cart
     */
    @Transactional(readOnly = true)
    public CartView view(UUID userId) {
        return toView(carts.findById(userId).orElseGet(() -> new Cart(userId)));
    }

    /**
     * Sets a product's quantity in the cart.
     *
     * @param userId the owner
     * @param productId product to add or change
     * @param quantity new quantity
     * @return the cart after the change
     * @throws ConflictException if the user has no profile yet, the product is inactive or the cart is full
     * @throws NotFoundException if the catalog has no such product
     */
    @Transactional
    public CartView setItem(UUID userId, UUID productId, int quantity) {
        if (!users.existsById(userId)) {
            throw new ConflictException("USER_NOT_REGISTERED", "Create your profile before adding to the cart");
        }
        KnownProduct product = products.findById(productId)
                .orElseThrow(() -> new NotFoundException("PRODUCT_NOT_FOUND", "Product not found"));
        if (!product.isActive()) {
            throw new ConflictException("PRODUCT_INACTIVE", "Product is no longer sold");
        }
        Cart cart = carts.lock(userId).orElseGet(() -> new Cart(userId));
        cart.setItem(productId, quantity);
        return toView(saveAndPublish(cart));
    }

    /**
     * Removes a product from the cart. Removing a product that is not there changes nothing.
     *
     * @param userId the owner
     * @param productId product to remove
     * @return the cart after the change
     */
    @Transactional
    public CartView removeItem(UUID userId, UUID productId) {
        Cart cart = carts.lock(userId).orElse(null);
        if (cart == null || !cart.removeItem(productId)) {
            return view(userId);
        }
        return toView(saveAndPublish(cart));
    }

    /**
     * Empties the cart.
     *
     * @param userId the owner
     */
    @Transactional
    public void clear(UUID userId) {
        carts.lock(userId).filter(Cart::clear).ifPresent(this::saveAndPublish);
    }

    /**
     * Empties the cart after checkout, but only if it is still the revision that was bought, so
     * items added after checkout started are kept.
     *
     * @param userId the owner
     * @param revision the cart revision the order was placed from
     */
    @Transactional
    public void clearAfterOrder(UUID userId, long revision) {
        carts.lock(userId).ifPresent(cart -> {
            if (cart.getRevision() != revision) {
                log.debug("Cart of {} changed since checkout ({} != {}); keeping it", userId, cart.getRevision(), revision);
            } else if (cart.clear()) {
                saveAndPublish(cart);
            }
        });
    }

    private Cart saveAndPublish(Cart cart) {
        Cart saved;
        try {
            saved = carts.saveAndFlush(cart);
        } catch (DataIntegrityViolationException exception) {
            // Two first requests for the same user created the cart at the same moment.
            throw new ConflictException("CONCURRENT_UPDATE", "The cart was changed by another request. Retry.");
        }
        outbox.append(Topics.CARTS, saved.getUserId().toString(), CartEvents.CHANGED, CartEvents.snapshot(saved));
        return saved;
    }

    private CartView toView(Cart cart) {
        Map<UUID, KnownProduct> known = products.findAllById(cart.getItems().keySet()).stream()
                .collect(Collectors.toMap(KnownProduct::getProductId, Function.identity()));
        List<CartView.Line> lines = cart.getItems().entrySet().stream().map(entry -> {
            KnownProduct product = known.get(entry.getKey());
            if (product == null) {
                return new CartView.Line(entry.getKey(), null, null, entry.getValue(), null, false);
            }
            return new CartView.Line(product.getProductId(), product.getName(), product.getPrice(), entry.getValue(),
                    product.getPrice().multiply(BigDecimal.valueOf(entry.getValue())), product.isActive());
        }).toList();
        BigDecimal total = lines.stream().filter(CartView.Line::available).map(CartView.Line::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2);
        return new CartView(cart.getUserId(), cart.getRevision(), lines, total, cart.getUpdatedAt());
    }
}
