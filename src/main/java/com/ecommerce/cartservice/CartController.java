package com.ecommerce.cartservice;

import com.ecommerce.cartservice.CartModels.Cart;
import com.ecommerce.cartservice.CartModels.ItemInput;
import com.ecommerce.cartservice.CartModels.Line;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/carts/{userId}")
class CartController {
    private final CartService service;

    CartController(CartService service) {
        this.service = service;
    }

    @GetMapping
    Cart get(@PathVariable UUID userId) {
        return service.get(userId);
    }

    @PutMapping("/items/{productId}")
    Line setItem(@PathVariable UUID userId, @PathVariable UUID productId, @Valid @RequestBody ItemInput input) {
        return service.setItem(userId, productId, input);
    }

    @DeleteMapping("/items/{productId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeItem(@PathVariable UUID userId, @PathVariable UUID productId) {
        service.removeItem(userId, productId);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void clear(@PathVariable UUID userId) {
        service.clear(userId);
    }

    @DeleteMapping("/snapshots/{revision}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void clearSnapshot(@PathVariable UUID userId, @PathVariable UUID revision) {
        service.clearSnapshot(userId, revision);
    }
}
