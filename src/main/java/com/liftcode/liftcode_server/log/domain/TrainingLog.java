package com.liftcode.liftcode_server.log.domain;

import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.user.domain.User;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;
import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;

/**
 * A completed training day: a workout ({@link WorkoutLog}) or a rest day ({@link RestLog}). A log is written once,
 * when the user completes the day, and never changes, so it has no version. It is deleted only with its user.
 * <p>
 * A log made from a program item keeps the program, the item, the program's name and the item's position at that
 * time. They are plain values, not foreign keys, so the log outlives the program.
 */
@Entity
@Immutable
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "type")
@Table(name = "training_logs", check = {
        @CheckConstraint(name = "training_logs_time_order", constraint = "completed_at >= started_at"),
        @CheckConstraint(name = "training_logs_program_snapshot", constraint =
                "num_nulls(program_id, program_item_id, program_name_snapshot, item_position_snapshot) in (0, 4)"),
        @CheckConstraint(name = "training_logs_workout_details", constraint = """
                type <> 'WORKOUT' or (
                    workout_name_snapshot is not null and length(trim(workout_name_snapshot)) between 1 and 40
                    and duration_seconds is not null and duration_seconds >= 0
                    and notes is not null
                    and source_workout_id is not null
                )
                """)
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public abstract class TrainingLog {

    @Id
    private UUID id;

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Column(nullable = false, updatable = false)
    private Instant startedAt;

    @Column(nullable = false, updatable = false)
    private Instant completedAt;

    private UUID programId;

    private UUID programItemId;

    @Column(check = @CheckConstraint(
            constraint = "length(trim(program_name_snapshot)) between 1 and " + Program.MAX_NAME_LENGTH))
    private String programNameSnapshot;

    @Column(check = @CheckConstraint(constraint = "item_position_snapshot >= 0"))
    private Integer itemPositionSnapshot;

    @CreationTimestamp
    @ColumnDefault("CURRENT_TIMESTAMP")
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected TrainingLog(@NonNull UUID id, @NonNull User user, @NonNull Instant startedAt, @NonNull Instant completedAt,
                          @Nullable ProgramSnapshot programSnapshot) {
        this.id = id;
        this.user = user;
        this.startedAt = startedAt;
        this.completedAt = completedAt;
        if (programSnapshot != null) {
            this.programId = programSnapshot.programId();
            this.programItemId = programSnapshot.programItemId();
            this.programNameSnapshot = programSnapshot.programName();
            this.itemPositionSnapshot = programSnapshot.itemPosition();
        }
    }

    /** The program item a log was made from, as it was when the day was completed. */
    public record ProgramSnapshot(@NonNull UUID programId, @NonNull UUID programItemId, @NonNull String programName,
                                  int itemPosition) {}
}
