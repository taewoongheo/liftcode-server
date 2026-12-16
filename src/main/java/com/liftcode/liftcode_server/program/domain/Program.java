package com.liftcode.liftcode_server.program.domain;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;
import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;

@Entity
@Table(name = "programs", indexes = @Index(name = "programs_user_id_idx", columnList = "user_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Program extends VersionedEntity {

    /** The longest name allowed, counted in characters after removing surrounding spaces. */
    public static final int MAX_NAME_LENGTH = 50;
    /** The days a program has at most, as the app's editor allows. */
    public static final int MAX_ITEMS = 14;

    @Id
    private UUID id;

    public Program(@NonNull UUID id, @NonNull User user, @NonNull String name, @NonNull Instant progressStartedAt) {
        this.id = id;
        this.user = user;
        this.name = name;
        this.progressStartedAt = progressStartedAt;
    }

    public void changeName(@NonNull String name) {
        this.name = name;
    }

    public void updateProgressStartedAt(@NonNull Instant progressStartedAt) {
        this.progressStartedAt = progressStartedAt;
    }

    @ManyToOne(fetch = LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, check = @CheckConstraint(constraint = "length(trim(name)) between 1 and " + MAX_NAME_LENGTH))
    private String name;

    @Column(name = "progress_started_at", nullable = false)
    private Instant progressStartedAt;
}
