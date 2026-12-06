package com.ecommerce.cartservice.api;

import com.ecommerce.cartservice.domain.CartService;
import com.ecommerce.cartservice.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cart endpoints. A user works on their own cart ({@code /me} or their user ID); {@code admin} can
 * read and change any cart for support.
 */
@RestController
@RequestMapping(ApiPaths.CARTS)
@Tag(name = "Carts", description = "Shopping carts")
public class CartController {

    private static final String SELF_OR_ADMIN = "hasRole('ADMIN') or #userId.toString() == authentication.name";

    private final CartService carts;

    /**
     * Creates the controller.
     *
     * @param carts cart rules
     */
    public CartController(CartService carts) {
        this.carts = carts;
    }

    /**
     * Returns the caller's cart.
     *
     * @param caller the authenticated caller
     * @return the cart
     */
    @GetMapping("/me")
    @Operation(summary = "Get the caller's cart")
    public CartResponse mine(Authentication caller) {
        return CartResponse.from(carts.view(CurrentUser.id(caller)));
    }

    /**
     * Returns a cart.
     *
     * @param userId the owner
     * @return the cart
     */
    @GetMapping("/{userId}")
    @PreAuthorize(SELF_OR_ADMIN)
    @Operation(summary = "Get a cart (own, or any as admin)")
    public CartResponse get(@PathVariable UUID userId) {
        return CartResponse.from(carts.view(userId));
    }

    /**
     * Sets a product's quantity, adding it if needed.
     *
     * @param userId the owner
     * @param productId the product
     * @param request the quantity
     * @return the cart after the change
     */
    @PutMapping("/{userId}/items/{productId}")
    @PreAuthorize(SELF_OR_ADMIN)
    @Operation(summary = "Set a product's quantity")
    public CartResponse setItem(@PathVariable UUID userId, @PathVariable UUID productId,
            @Valid @RequestBody CartItemRequest request) {
        return CartResponse.from(carts.setItem(userId, productId, request.quantity()));
    }

    /**
     * Removes a product.
     *
     * @param userId the owner
     * @param productId the product
     * @return the cart after the change
     */
    @DeleteMapping("/{userId}/items/{productId}")
    @PreAuthorize(SELF_OR_ADMIN)
    @Operation(summary = "Remove a product")
    public CartResponse removeItem(@PathVariable UUID userId, @PathVariable UUID productId) {
        return CartResponse.from(carts.removeItem(userId, productId));
    }

    /**
     * Empties the cart.
     *
     * @param userId the owner
     * @return 204
     */
    @DeleteMapping("/{userId}")
    @PreAuthorize(SELF_OR_ADMIN)
    @Operation(summary = "Empty the cart")
    public ResponseEntity<Void> clear(@PathVariable UUID userId) {
        carts.clear(userId);
        return ResponseEntity.noContent().build();
    }
}
