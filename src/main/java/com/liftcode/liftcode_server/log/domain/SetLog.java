package com.liftcode.liftcode_server.log.domain;

import com.liftcode.liftcode_server.common.domain.WeightUnit;
import com.liftcode.liftcode_server.workout.domain.SetType;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;

/**
 * A set the user did in an {@link ExerciseLog}. A set after the first of a drop or myo group points to that first
 * set, as a planned workout set does. Sets are never reordered, so the order is a plain position from 0.
 */
@Entity
@Immutable
@Table(name = "set_logs",
        // Deleting a set looks up its child sets. Without the index each deleted set reads the whole table.
        indexes = @Index(name = "set_logs_parent_set_log_id_idx", columnList = "parent_set_log_id"),
        uniqueConstraints = @UniqueConstraint(columnNames = {"exercise_log_id", "position"}),
        check = @CheckConstraint(name = "set_logs_not_own_parent", constraint = "parent_set_log_id <> id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SetLog {

    @Id
    private UUID id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "exercise_log_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private ExerciseLog exerciseLog;

    @Column(nullable = false, check = @CheckConstraint(constraint = "position >= 0"))
    private int position;

    @ManyToOne(fetch = LAZY)
    @JoinColumn(name = "parent_set_log_id", updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private SetLog parentSetLog;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SetType setType;

    @Column(check = @CheckConstraint(constraint = "actual_weight >= 0"))
    private Double actualWeight;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WeightUnit actualWeightUnit;

    @Column(check = @CheckConstraint(constraint = "actual_reps between 1 and 9999"))
    private Integer actualReps;

    @Column(check = @CheckConstraint(constraint = "actual_rir between 0 and 5"))
    private Integer actualRir;

    @Column(check = @CheckConstraint(constraint = "actual_duration_seconds >= 0"))
    private Integer actualDurationSeconds;

    @Column(check = @CheckConstraint(constraint = "actual_distance >= 0"))
    private Double actualDistance;

    /** Creates the set at the end of the exercise's sets. */
    public SetLog(@NonNull UUID id, @NonNull ExerciseLog exerciseLog, @Nullable SetLog parentSetLog,
                  @NonNull SetType setType, @Nullable Double actualWeight, @NonNull WeightUnit actualWeightUnit,
                  @Nullable Integer actualReps, @Nullable Integer actualRir, @Nullable Integer actualDurationSeconds,
                  @Nullable Double actualDistance) {
        this.id = id;
        this.exerciseLog = exerciseLog;
        this.position = exerciseLog.getSetLogs().size();
        this.parentSetLog = parentSetLog;
        this.setType = setType;
        this.actualWeight = actualWeight;
        this.actualWeightUnit = actualWeightUnit;
        this.actualReps = actualReps;
        this.actualRir = actualRir;
        this.actualDurationSeconds = actualDurationSeconds;
        this.actualDistance = actualDistance;
        exerciseLog.addSetLog(this);
    }
}
