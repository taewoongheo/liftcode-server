package com.liftcode.liftcode_server.body.domain;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.annotations.ColumnDefault;

import java.util.UUID;

/**
 * A user's measurement units. A user has at most one. The setting has a random ID, as other synced rows do, and sync
 * checks that the user has no other setting when one is created.
 */
@Entity
@Table(name = "measurement_settings")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MeasurementSetting extends VersionedEntity {

    @Id
    private UUID id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @ColumnDefault("'KM'")
    private DistanceUnit distanceUnit;

    public MeasurementSetting(@NonNull UUID id, @NonNull User user, @NonNull DistanceUnit distanceUnit) {
        this.id = id;
        this.user = user;
        this.distanceUnit = distanceUnit;
    }

    public void changeDistanceUnit(@NonNull DistanceUnit distanceUnit) {
        this.distanceUnit = distanceUnit;
    }

    public enum DistanceUnit {
        KM, MI
    }
}
