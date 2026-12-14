package com.liftcode.liftcode_server.setting.domain;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;

/**
 * A user's workout preferences. A user has at most one. The setting has a random ID, as other synced rows do, and sync
 * checks that the user has no other setting when one is created.
 */
@Entity
@Table(name = "workout_settings")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkoutSetting extends VersionedEntity {

    @Id
    private UUID id;

    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Column(nullable = false)
    @ColumnDefault("true")
    private boolean rirTrackingEnabled;

    @Column(nullable = false)
    @ColumnDefault("true")
    private boolean restTimerEnabled;

    public WorkoutSetting(
            @NonNull UUID id,
            @NonNull User user,
            boolean rirTrackingEnabled,
            boolean restTimerEnabled) {
        this.id = id;
        this.user = user;
        change(rirTrackingEnabled, restTimerEnabled);
    }

    public void change(boolean rirTrackingEnabled, boolean restTimerEnabled) {
        this.rirTrackingEnabled = rirTrackingEnabled;
        this.restTimerEnabled = restTimerEnabled;
    }
}
