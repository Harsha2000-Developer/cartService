package com.ecommerce.cartservice.repository;

import com.ecommerce.cartservice.model.ProductCopy;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Product copies, from {@code products.v1}. */
public interface ProductCopyRepository extends JpaRepository<ProductCopy, UUID> {}
