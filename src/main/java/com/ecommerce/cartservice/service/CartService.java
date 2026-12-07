package com.ecommerce.cartservice.service;

import com.ecommerce.cartservice.event.KafkaTopics;
import com.ecommerce.cartservice.event.outgoing.CartEvents;
import com.ecommerce.cartservice.event.outgoing.EventPublisher;
import com.ecommerce.cartservice.exception.ConflictException;
import com.ecommerce.cartservice.exception.NotFoundException;
import com.ecommerce.cartservice.model.Cart;
import com.ecommerce.cartservice.model.CartView;
import com.ecommerce.cartservice.model.ProductCopy;
import com.ecommerce.cartservice.repository.CartRepository;
import com.ecommerce.cartservice.repository.ProductCopyRepository;
import com.ecommerce.cartservice.repository.UserCopyRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Business rules for carts. Every change publishes the full cart on {@code carts.v1} through the
 * outbox, which is how checkout learns what to sell.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CartService {

    private final CartRepository cartRepository;
    private final UserCopyRepository userCopyRepository;
    private final ProductCopyRepository productCopyRepository;
    private final EventPublisher eventPublisher;

    /**
     * Returns a user's cart with prices. A user who never added anything has an empty cart.
     *
     * @param userId the owner
     * @return the cart
     */
    @Transactional(readOnly = true)
    public CartView getCart(UUID userId) {
        return buildCartView(cartRepository.findById(userId).orElseGet(() -> new Cart(userId)));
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
    public CartView setItemQuantity(UUID userId, UUID productId, int quantity) {
        if (!userCopyRepository.existsById(userId)) {
            log.info("User {} has no profile yet, so cannot add to a cart", userId);
            throw new ConflictException("USER_NOT_REGISTERED", "Create your profile before adding to the cart");
        }
        ProductCopy product = productCopyRepository.findById(productId)
                .orElseThrow(() -> {
                    log.info("User {} tried to add unknown product {}", userId, productId);
                    return new NotFoundException("PRODUCT_NOT_FOUND", "Product not found");
                });
        if (!product.isActive()) {
            log.info("User {} tried to add product {} which is no longer sold", userId, productId);
            throw new ConflictException("PRODUCT_INACTIVE", "Product is no longer sold");
        }
        Cart cart = cartRepository.lock(userId).orElseGet(() -> new Cart(userId));
        cart.setItem(productId, quantity);
        log.info("Cart of user {}: product {} quantity set to {}", userId, productId, quantity);
        return buildCartView(saveCartAndPublishEvent(cart));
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
        Cart cart = cartRepository.lock(userId).orElse(null);
        if (cart == null || !cart.removeItem(productId)) {
            return getCart(userId);
        }
        log.info("Cart of user {}: removed product {}", userId, productId);
        return buildCartView(saveCartAndPublishEvent(cart));
    }

    /**
     * Empties the cart.
     *
     * @param userId the owner
     */
    @Transactional
    public void emptyCart(UUID userId) {
        cartRepository.lock(userId).filter(Cart::clear).ifPresent(cart -> {
            saveCartAndPublishEvent(cart);
            log.info("Emptied the cart of user {}", userId);
        });
    }

    /**
     * Empties the cart after checkout, but only if it is still the revision that was bought, so
     * items added after checkout started are kept.
     *
     * @param userId the owner
     * @param revision the cart revision the order was placed from
     */
    @Transactional
    public void emptyCartAfterOrder(UUID userId, long revision) {
        cartRepository.lock(userId).ifPresent(cart -> {
            if (cart.getRevision() != revision) {
                log.debug("Cart of {} changed since checkout ({} != {}); keeping it", userId, cart.getRevision(), revision);
            } else if (cart.clear()) {
                saveCartAndPublishEvent(cart);
                log.info("Emptied the cart of user {} because the order was confirmed", userId);
            }
        });
    }

    private Cart saveCartAndPublishEvent(Cart cart) {
        Cart saved;
        try {
            saved = cartRepository.saveAndFlush(cart);
        } catch (DataIntegrityViolationException exception) {
            // Two first requests for the same user created the cart at the same moment.
            log.warn("Two requests created the cart of user {} at the same time; asking the client to retry",
                    cart.getUserId());
            throw new ConflictException("CONCURRENT_UPDATE", "The cart was changed by another request. Retry.");
        }
        eventPublisher.publish(KafkaTopics.CARTS, saved.getUserId().toString(), CartEvents.CHANGED, CartEvents.snapshot(saved));
        return saved;
    }

    private CartView buildCartView(Cart cart) {
        Map<UUID, ProductCopy> known = productCopyRepository.findAllById(cart.getItems().keySet()).stream()
                .collect(Collectors.toMap(ProductCopy::getProductId, Function.identity()));
        List<CartView.Line> lines = cart.getItems().entrySet().stream().map(entry -> {
            ProductCopy product = known.get(entry.getKey());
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
