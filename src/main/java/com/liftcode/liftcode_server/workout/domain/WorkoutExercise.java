package com.liftcode.liftcode_server.workout.domain;

import com.liftcode.liftcode_server.common.domain.OrderedItem;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static jakarta.persistence.CascadeType.ALL;

/**
 * An exercise in a workout. Its ID is random, as a program item's is. A workout has each exercise once, and a superset
 * links two adjacent exercises. These rules span several exercises, so {@link ExerciseLineup} checks them.
 * <p>
 * Swapping the exercise for another one changes its exercise key and keeps its ID and its sets.
 */
@Entity
@Table(name = "workout_exercises", uniqueConstraints = @UniqueConstraint(columnNames = {"workout_id", "sort_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkoutExercise extends OrderedItem {

    /** The sets an exercise has at most, as the app's editor allows. */
    public static final int MAX_SETS = 20;

    @Id
    private UUID id;

    public WorkoutExercise(
            @NonNull UUID id,
            @NonNull Workout workout,
            @NonNull String exerciseKey,
            String sortKey,
            @NonNull SupersetPartner supersetWith) {
        super(sortKey);
        this.id = id;
        this.workout = workout;
        this.exerciseKey = exerciseKey;
        this.supersetWith = supersetWith;
    }

    public void changeExerciseKey(@NonNull String exerciseKey) {
        this.exerciseKey = exerciseKey;
    }

    /** Links or unlinks the exercise. A client changes both exercises of a pair in one operation. */
    public void changeSupersetWith(@NonNull SupersetPartner supersetWith) {
        this.supersetWith = supersetWith;
    }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "workout_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Workout workout;

    @OneToMany(mappedBy = "workoutExercise", cascade = ALL)
    @OrderBy("sortKey ASC")
    private List<WorkoutSet> workoutSets = new ArrayList<>();

    @Column(nullable = false,
            check = @CheckConstraint(constraint = "length(trim(exercise_key)) > 0"))
    private String exerciseKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SupersetPartner supersetWith;
}
