package com.ecommerce.cartservice.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/** This service's record that a user has a profile, built from {@code users.v1}. */
@Entity
@Table(name = "known_users")
public class KnownUser {

    @Id
    @Column(name = "user_id")
    private UUID userId;

    @Column(nullable = false, length = 120)
    private String name;

    /** Required by JPA. */
    protected KnownUser() {}

    /**
     * Creates the record.
     *
     * @param userId user ID
     * @param name display name
     */
    public KnownUser(UUID userId, String name) {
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

    /** @return the user ID */
    public UUID getUserId() {
        return userId;
    }

    /** @return the display name */
    public String getName() {
        return name;
    }
}
