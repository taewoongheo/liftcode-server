package com.liftcode.liftcode_server.auth.domain;

import com.liftcode.liftcode_server.user.domain.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;
import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;

/**
 * A signed-in device. Each sign-in stores one row, and the row lives until that device signs out or the user
 * signs out of every device. The token does not expire and is not rotated on refresh.
 * Only the token's SHA-256 hash is stored, so a copy of the table cannot be used to refresh.
 */
@Entity
@Table(name = "refresh_tokens", indexes = @Index(name = "refresh_tokens_user_id_idx", columnList = "user_id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class RefreshToken {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public RefreshToken(@NonNull User user, @NonNull String tokenHash) {
        this.user = user;
        this.tokenHash = tokenHash;
    }
}
