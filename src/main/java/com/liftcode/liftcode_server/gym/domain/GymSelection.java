package com.liftcode.liftcode_server.gym.domain;

import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import com.liftcode.liftcode_server.user.domain.User;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;

/**
 * A user's default gym. A user has at most one selection, because {@code user_id} is unique.
 * <p>
 * The gym is null when none is selected. Deleting the gym empties it in the database and keeps the row and its
 * version, so a device that selected another gym while it was offline can still push that change.
 */
@Entity
@Table(name = "gym_selections")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GymSelection extends VersionedEntity {

    @Id
    private UUID id;

    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @OneToOne(fetch = LAZY)
    @JoinColumn(name = "gym_id", unique = true)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Gym gym;

    public GymSelection(@NonNull UUID id, @NonNull User user, @Nullable Gym gym) {
        this.id = id;
        this.user = user;
        this.gym = gym;
    }

    public void select(@Nullable Gym gym) {
        this.gym = gym;
    }
}
