package com.ecommerce.cartservice.persistence;

import com.ecommerce.cartservice.domain.Cart;
import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.query.Param;

/** Carts by user. */
public interface CartRepository extends JpaRepository<Cart, UUID> {

    /**
     * Locks a cart so changes to it run one at a time.
     *
     * @param userId the owner
     * @return the cart, if stored
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
    @Query("select cart from Cart cart where cart.userId = :id")
    Optional<Cart> lock(@Param("id") UUID userId);
}
