package com.liftcode.liftcode_server.log.domain;

import com.liftcode.liftcode_server.user.domain.User;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static jakarta.persistence.CascadeType.PERSIST;

/**
 * A completed workout, with the exercises and sets the user did, in order. The workout's name is kept as it was when
 * the workout was completed. The source workout is a plain value, not a foreign key, so the log outlives it.
 */
@Entity
@DiscriminatorValue("WORKOUT")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WorkoutLog extends TrainingLog {

    public static final int MAX_NOTES_LENGTH = 500;

    private Instant startedAt;

    private UUID sourceWorkoutId;

    private String workoutNameSnapshot;

    private Integer durationSeconds;

    @Column(length = MAX_NOTES_LENGTH)
    private String notes;

    @OneToMany(mappedBy = "workoutLog", cascade = PERSIST)
    @OrderBy("position ASC")
    private List<ExerciseLog> exerciseLogs = new ArrayList<>();

    public WorkoutLog(UUID id, User user, @NonNull Instant startedAt, Instant completedAt, @Nullable ProgramSnapshot programSnapshot,
                      @NonNull UUID sourceWorkoutId, @NonNull String workoutNameSnapshot, int durationSeconds,
                      @NonNull String notes) {
        super(id, user, completedAt, programSnapshot);
        this.startedAt = startedAt;
        this.sourceWorkoutId = sourceWorkoutId;
        this.workoutNameSnapshot = workoutNameSnapshot;
        this.durationSeconds = durationSeconds;
        this.notes = notes;
    }

    /** Adds an exercise when the log is built, before it is saved. A saved log never changes. */
    void addExerciseLog(ExerciseLog exerciseLog) {
        exerciseLogs.add(exerciseLog);
    }
}
