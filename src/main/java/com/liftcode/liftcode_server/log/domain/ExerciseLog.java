package com.liftcode.liftcode_server.log.domain;

import com.liftcode.liftcode_server.exercise.domain.TrackingType;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static jakarta.persistence.CascadeType.PERSIST;
import static jakarta.persistence.FetchType.LAZY;

/**
 * An exercise of a {@link WorkoutLog}, with the tracking type it had when the workout was completed. Exercises are
 * never reordered, so the order is a plain position from 0 rather than a sort key.
 */
@Entity
@Immutable
@Table(name = "exercise_logs", uniqueConstraints = @UniqueConstraint(columnNames = {"training_log_id", "position"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ExerciseLog {

    @Id
    private UUID id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "training_log_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private WorkoutLog workoutLog;

    @Column(nullable = false, check = @CheckConstraint(constraint = "position >= 0"))
    private int position;

    @Column(nullable = false)
    private String exerciseKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private TrackingType trackingType;

    @Column(nullable = false)
    private boolean supersetWithNext;

    @OneToMany(mappedBy = "exerciseLog", cascade = PERSIST)
    @OrderBy("position ASC")
    private List<SetLog> setLogs = new ArrayList<>();

    /** Creates the exercise at the end of the workout's exercises. */
    public ExerciseLog(@NonNull UUID id, @NonNull WorkoutLog workoutLog, @NonNull String exerciseKey,
                       @NonNull TrackingType trackingType, boolean supersetWithNext) {
        this.id = id;
        this.workoutLog = workoutLog;
        this.position = workoutLog.getExerciseLogs().size();
        this.exerciseKey = exerciseKey;
        this.trackingType = trackingType;
        this.supersetWithNext = supersetWithNext;
        workoutLog.addExerciseLog(this);
    }

    /** Adds a set when the log is built, before it is saved. A saved log never changes. */
    void addSetLog(SetLog setLog) {
        setLogs.add(setLog);
    }
}
