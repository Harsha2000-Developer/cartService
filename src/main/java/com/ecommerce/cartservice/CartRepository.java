package com.ecommerce.cartservice;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface CartRepository extends JpaRepository<CartEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select entity from CartEntity entity where entity.userId = :id")
    Optional<CartEntity> findLocked(@Param("id") UUID id);
}
