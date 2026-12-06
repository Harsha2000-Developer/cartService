package com.ecommerce.cartservice.persistence;

import com.ecommerce.cartservice.domain.KnownUser;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Users with a profile, from {@code users.v1}. */
public interface KnownUserRepository extends JpaRepository<KnownUser, UUID> {}
