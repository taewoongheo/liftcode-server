package com.liftcode.liftcode_server.workout.domain;

import com.liftcode.liftcode_server.common.domain.OrderedItem;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static jakarta.persistence.CascadeType.ALL;

/**
 * An exercise in a workout. A workout has each exercise at most once, so the ID is derived from the workout and
 * the exercise key (see {@link #idOf}). Two devices that add the same exercise to the same workout create the same
 * ID, and the second create is a conflict on that ID (study/09-natural-key-conflict.md).
 * The exercise key cannot change, because the ID would change with it.
 */
@Entity
@Table(name = "workout_exercises", uniqueConstraints = @UniqueConstraint(columnNames = {"workout_id", "sort_key"}),
        check = @CheckConstraint(name = "workout_exercise_sync_id",
                constraint = "id = md5(workout_id::text || ':workout_exercises:' || exercise_key)::uuid"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkoutExercise extends OrderedItem {

    @Id
    private UUID id;

    public WorkoutExercise(
            @NonNull Workout workout,
            @NonNull String exerciseKey,
            String sortKey,
            boolean supersetWithNext) {
        super(sortKey);
        this.id = idOf(workout.getId(), exerciseKey);
        this.workout = workout;
        this.exerciseKey = exerciseKey;
        this.supersetWithNext = supersetWithNext;
    }

    /**
     * Returns the ID of the exercise with this key in this workout. It must equal the database's
     * {@code md5(workout_id::text || ':workout_exercises:' || exercise_key)::uuid}, which the check constraint
     * {@code workout_exercise_sync_id} enforces, so that every device derives the same ID.
     */
    public static UUID idOf(@NonNull UUID workoutId, @NonNull String exerciseKey) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5")
                    .digest((workoutId + ":workout_exercises:" + exerciseKey).getBytes(StandardCharsets.UTF_8));
            // The database casts the 32 hex digits to a UUID as they are, without setting version bits,
            // so UUID.nameUUIDFromBytes would not match it.
            ByteBuffer buffer = ByteBuffer.wrap(digest);
            return new UUID(buffer.getLong(), buffer.getLong());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 is not available", e);
        }
    }

    public void changeSupersetWithNext(boolean supersetWithNext) {
        this.supersetWithNext = supersetWithNext;
    }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "workout_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Workout workout;

    @OneToMany(mappedBy = "workoutExercise", cascade = ALL)
    @OrderBy("sortKey ASC")
    private List<WorkoutSet> workoutSets = new ArrayList<>();

    @Column(nullable = false, updatable = false,
            check = @CheckConstraint(constraint = "length(trim(exercise_key)) > 0"))
    private String exerciseKey;

    @Column(nullable = false)
    private boolean supersetWithNext;
}
