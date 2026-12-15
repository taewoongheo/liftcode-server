package com.liftcode.liftcode_server.workout.domain;

import com.liftcode.liftcode_server.common.domain.OrderedItem;
import com.liftcode.liftcode_server.exercise.domain.TrackingType;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static jakarta.persistence.CascadeType.ALL;
import static jakarta.persistence.FetchType.LAZY;

/**
 * A planned set of a workout exercise. Its ID is random, as an exercise's is.
 * <p>
 * A drop set or a myo set is a group: the first set of the group has no parent, and the sets after it point to it
 * with {@code parentWorkoutSet}. The group's rules span several sets, so {@code ExerciseSetList} checks them. What a
 * set may hold depends on what its exercise measures, which {@link #misfit} checks.
 */
@Entity
@Table(name = "workout_sets",
        // Deleting a set looks up its child sets. Without the index each deleted set reads the whole table.
        indexes = @Index(name = "workout_sets_parent_workout_set_id_idx", columnList = "parent_workout_set_id"),
        uniqueConstraints = @UniqueConstraint(columnNames = {"workout_exercise_id", "sort_key"}),
        check = {
                @CheckConstraint(name = "workout_sets_reps_order", constraint = "target_reps_min <= target_reps_max"),
                @CheckConstraint(name = "workout_sets_not_own_parent", constraint = "parent_workout_set_id <> id")
        })
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkoutSet extends OrderedItem {

    public static final int MAX_REPS = 9_999;
    public static final int MAX_DURATION_SECONDS = 999_999;
    /** 999,999.99 miles in kilometers, the largest distance the app accepts. */
    public static final double MAX_DISTANCE = 1_609_343.98390756;

    private static final Map<TrackingType, Set<SetType>> ALLOWED_SET_TYPES = Map.of(
            TrackingType.REPS, EnumSet.of(SetType.WORKING, SetType.WARMUP, SetType.MYO, SetType.FAILURE),
            TrackingType.WEIGHT_REPS, EnumSet.allOf(SetType.class),
            TrackingType.TIME, EnumSet.of(SetType.WORKING, SetType.WARMUP),
            TrackingType.TIME_DISTANCE, EnumSet.of(SetType.WORKING, SetType.WARMUP));

    @Id
    private UUID id;

    public WorkoutSet(@NonNull UUID id, @NonNull WorkoutExercise workoutExercise, @Nullable WorkoutSet parentWorkoutSet,
                      String sortKey, @NonNull SetType setType, @NonNull Targets targets) {
        super(sortKey);
        this.id = id;
        this.workoutExercise = workoutExercise;
        this.parentWorkoutSet = parentWorkoutSet;
        this.setType = setType;
        changeTargets(targets);
    }

    /** Puts the set in a group under the parent, or takes it out of its group when the parent is null. */
    public void changeParentWorkoutSet(@Nullable WorkoutSet parentWorkoutSet) {
        this.parentWorkoutSet = parentWorkoutSet;
    }

    public void changeSetType(@NonNull SetType setType) {
        this.setType = setType;
    }

    public void changeTargets(@NonNull Targets targets) {
        this.targetRepsMin = targets.repsMin();
        this.targetRepsMax = targets.repsMax();
        this.targetDurationSeconds = targets.durationSeconds();
        this.targetDistance = targets.distance();
    }

    /**
     * Returns why a set with the set type and targets does not fit an exercise that measures the tracking type, or
     * null when it fits. The app's plan editor keeps the same rules: each tracking type allows some set types, and an
     * exercise that counts reps needs a reps range. It takes values rather than a set, so a set can be checked as an
     * operation would leave it.
     */
    public static @Nullable String misfit(@NonNull SetType setType, @NonNull Targets targets,
                                          @NonNull TrackingType trackingType, boolean repsTargetOptional) {
        if (!ALLOWED_SET_TYPES.get(trackingType).contains(setType)) {
            return "Set type " + setType + " is not allowed for " + trackingType;
        }
        boolean countsReps = trackingType == TrackingType.REPS || trackingType == TrackingType.WEIGHT_REPS;
        boolean noReps = targets.repsMin() == null && targets.repsMax() == null;
        if (countsReps && !(repsTargetOptional && noReps)
                && !(isRepsTarget(targets.repsMin()) && isRepsTarget(targets.repsMax()))) {
            return "A set of an exercise that counts reps needs targetRepsMin and targetRepsMax from 1 to " + MAX_REPS;
        }
        return null;
    }

    private static boolean isRepsTarget(@Nullable Integer reps) {
        return reps != null && reps >= 1;
    }

    /** A set's targets. Any of them can be null. */
    public record Targets(@Nullable Integer repsMin, @Nullable Integer repsMax,
                          @Nullable Integer durationSeconds, @Nullable Double distance) {}

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "workout_exercise_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private WorkoutExercise workoutExercise;

    @ManyToOne(fetch = LAZY)
    @JoinColumn(name = "parent_workout_set_id")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private WorkoutSet parentWorkoutSet;

    @OneToMany(mappedBy = "parentWorkoutSet", cascade = ALL)
    @OrderBy("sortKey ASC")
    private List<WorkoutSet> workoutSets = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SetType setType;

    @Column(check = @CheckConstraint(constraint = "target_reps_min between 0 and 9999"))
    private Integer targetRepsMin;

    @Column(check = @CheckConstraint(constraint = "target_reps_max between 0 and 9999"))
    private Integer targetRepsMax;

    private Integer targetDurationSeconds;

    private Double targetDistance;
}
