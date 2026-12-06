package com.ecommerce.cartservice.persistence;

import com.ecommerce.cartservice.domain.KnownProduct;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Product copies, from {@code products.v1}. */
public interface KnownProductRepository extends JpaRepository<KnownProduct, UUID> {}
