package com.ecommerce.cartservice;

import com.ecommerce.cartservice.CartModels.Cart;
import com.ecommerce.cartservice.CartModels.ItemInput;
import com.ecommerce.cartservice.CartModels.Line;
import com.ecommerce.cartservice.CartModels.Product;
import jakarta.validation.Validator;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class CartService {
    private final CartRepository repository;
    private final TransactionTemplate transactions;
    private final ServiceClient users;
    private final ServiceClient products;

    CartService(CartRepository repository, TransactionTemplate transactions, Validator validator,
                 @Value("${services.users}") String usersUrl,
                 @Value("${services.products}") String productsUrl) {
        this.repository = repository;
        this.transactions = transactions;
        users = new ServiceClient("users", usersUrl, validator);
        products = new ServiceClient("products", productsUrl, validator);
    }

    Cart get(UUID userId) {
        ensureCart(userId);
        return transactions.execute(transaction -> {
            CartEntity cart = requireLocked(userId);
            List<Line> lines = cart.items().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey(Comparator.comparing(UUID::toString)))
                    .map(entry -> new Line(entry.getKey(), entry.getValue()))
                    .toList();
            return new Cart(userId, cart.revision(), lines);
        });
    }

    Line setItem(UUID userId, UUID productId, ItemInput input) {
        ensureCart(userId);
        Product product = products.get(Product.class, "/products/{id}", productId);
        if (!product.active()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Product is inactive");
        }
        transactions.executeWithoutResult(transaction -> requireLocked(userId).setItem(productId, input.quantity()));
        return new Line(productId, input.quantity());
    }

    void removeItem(UUID userId, UUID productId) {
        ensureCart(userId);
        transactions.executeWithoutResult(transaction -> requireLocked(userId).removeItem(productId));
    }

    void clear(UUID userId) {
        ensureCart(userId);
        transactions.executeWithoutResult(transaction -> requireLocked(userId).clear());
    }

    void clearSnapshot(UUID userId, UUID revision) {
        transactions.executeWithoutResult(transaction ->
                repository.findLocked(userId).filter(cart -> revision.equals(cart.revision())).ifPresent(CartEntity::clear));
    }

    private void ensureCart(UUID userId) {
        users.requireExists("/users/{id}", userId);
        if (!repository.existsById(userId)) {
            try {
                repository.saveAndFlush(new CartEntity(userId));
            } catch (DataIntegrityViolationException exception) {
                if (!repository.existsById(userId)) {
                    throw exception;
                }
            }
        }
    }

    private CartEntity requireLocked(UUID userId) {
        return repository.findLocked(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cart not found"));
    }
}
