package com.ecommerce.cartservice.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** This service's record that a user has a profile, built from {@code users.v1}. */
@Entity
@Table(name = "known_users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserCopy {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(nullable = false, length = 120)
    private String name;

    /**
     * Creates the record.
     *
     * @param userId user ID
     * @param name display name
     */
    public UserCopy(UUID userId, String name) {
        this.userId = userId;
        this.name = name;
    }

    /**
     * Updates the display name.
     *
     * @param name display name
     */
    public void rename(String name) {
        this.name = name;
    }
}
