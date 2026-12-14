package com.liftcode.liftcode_server.body.domain;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.common.domain.VersionedEntity;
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
 * A user's body profile. A user has at most one. The profile has a random ID, as other synced rows do, and sync checks
 * that the user has no other profile when one is created. Its fields are all set, or all null for a profile the user
 * has not filled in.
 */
@Entity
@Table(name = "user_body_profiles", check = @CheckConstraint(name = "body_profile_complete",
        constraint = "num_nonnulls(sex, birth_year, height_cm, weight_kg) in (0, 4)"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class UserBodyProfile extends VersionedEntity {

    @Id
    private UUID id;

    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Enumerated(EnumType.STRING)
    private Sex sex;

    @Column(check = @CheckConstraint(constraint = "birth_year between 1900 and extract(year from current_date)"))
    private Integer birthYear;

    @Column(check = @CheckConstraint(constraint = "height_cm between 80 and 250"))
    private Double heightCm;

    @Column(check = @CheckConstraint(constraint = "weight_kg > 0 and weight_kg <= 300"))
    private Double weightKg;

    public UserBodyProfile(@NonNull UUID id, @NonNull User user, @Nullable Sex sex, @Nullable Integer birthYear,
                           @Nullable Double heightCm, @Nullable Double weightKg) {
        this.id = id;
        this.user = user;
        change(sex, birthYear, heightCm, weightKg);
    }

    /** Replaces every field. Null for all of them clears the profile. */
    public void change(@Nullable Sex sex, @Nullable Integer birthYear, @Nullable Double heightCm,
                       @Nullable Double weightKg) {
        this.sex = sex;
        this.birthYear = birthYear;
        this.heightCm = heightCm;
        this.weightKg = weightKg;
    }

    public enum Sex {
        FEMALE, MALE
    }
}
