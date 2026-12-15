package com.liftcode.liftcode_server.account.domain;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * The work left at outside services after a user was deleted. It is stored in the transaction that deletes the
 * user, so the work is never lost: either both happen or neither does. The row is deleted when all work is done.
 */
@Entity
@Table(name = "account_deletion_jobs")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class AccountDeletionJob {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Not a foreign key, because the user no longer exists. */
    @Column(name = "user_id", nullable = false, unique = true, updatable = false)
    private UUID userId;

    /** Null when the user did not sign in with Apple, or once Apple has revoked the token. */
    @Column(name = "apple_refresh_token", columnDefinition = "text")
    private String appleRefreshToken;

    @Column(name = "revenue_cat_deleted", nullable = false)
    private boolean revenueCatDeleted;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public AccountDeletionJob(@NonNull UUID userId, String appleRefreshToken) {
        this.userId = userId;
        this.appleRefreshToken = appleRefreshToken;
    }
}
