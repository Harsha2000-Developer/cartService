package com.ecommerce.cartservice.repository;

import com.ecommerce.cartservice.model.UserCopy;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Users with a profile, from {@code users.v1}. */
public interface UserCopyRepository extends JpaRepository<UserCopy, UUID> {}
