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
 * Links a provider account to a user. The provider's subject identifies the account; an email address does not,
 * because a user can change it. A user can have one identity per provider, so an Apple account can be linked to
 * the same user later.
 */
@Entity
@Table(name = "user_identities", uniqueConstraints = @UniqueConstraint(
        name = "user_identities_provider_subject_key",
        columnNames = {"provider", "provider_subject"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class UserIdentity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private IdentityProvider provider;

    @Column(name = "provider_subject", nullable = false)
    private String providerSubject;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    public UserIdentity(@NonNull User user, @NonNull IdentityProvider provider, @NonNull String providerSubject) {
        this.user = user;
        this.provider = provider;
        this.providerSubject = providerSubject;
    }
}
