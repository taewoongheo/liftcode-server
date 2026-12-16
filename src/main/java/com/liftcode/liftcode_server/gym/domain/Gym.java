package com.liftcode.liftcode_server.gym.domain;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import jakarta.persistence.*;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;

@Entity
@Table(name = "gyms", indexes = @Index(name = "gyms_user_id_idx", columnList = "user_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Gym extends VersionedEntity {

    public static final int MAX_NAME_LENGTH = 20;

    @Id
    private UUID id;

    public Gym(@NonNull UUID id, @NonNull User user, @NonNull String name) {
        this.id = id;
        this.user = user;
        this.name = name;
    }

    @ManyToOne(fetch = LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = MAX_NAME_LENGTH, check = @CheckConstraint(constraint = "length(trim(name)) > 0"))
    private String name;

    @ElementCollection
    @BatchSize(size = 100)
    @CollectionTable(name = "gym_exercises", joinColumns = @JoinColumn(name = "gym_id"),
            indexes = @Index(columnList = "exercise_id, gym_id"))
    @Column(name = "exercise_id", nullable = false, check = @CheckConstraint(constraint = "length(trim(exercise_id)) > 0"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Set<String> exerciseIds = new HashSet<>();

    @ElementCollection
    @BatchSize(size = 100)
    @CollectionTable(name = "gym_equipment", joinColumns = @JoinColumn(name = "gym_id"))
    @Column(name = "equipment_id", nullable = false, check = @CheckConstraint(constraint = "length(trim(equipment_id)) > 0"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Set<String> equipmentIds = new HashSet<>();

    public void changeName(@NonNull String name) {
        this.name = name;
    }

    /** Replaces the available exercises. See {@link #replaceAll} for why the set is changed in place. */
    public void replaceExerciseIds(@NonNull Collection<String> exerciseIds) {
        replaceAll(this.exerciseIds, exerciseIds);
    }

    /** Replaces the available equipment. See {@link #replaceAll} for why the set is changed in place. */
    public void replaceEquipmentIds(@NonNull Collection<String> equipmentIds) {
        replaceAll(this.equipmentIds, equipmentIds);
    }

    /**
     * Removes the IDs that are gone and adds the new ones, so Hibernate deletes and inserts only those rows of the
     * collection table. Assigning a new set would delete every row and insert them all again. A set that ends up
     * unchanged is not marked dirty, so the gym's version stays as it was.
     */
    private static void replaceAll(Set<String> stored, Collection<String> next) {
        stored.retainAll(next);
        stored.addAll(next);
    }
}
