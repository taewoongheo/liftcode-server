package com.liftcode.liftcode_server.exercise.domain;

import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import com.liftcode.liftcode_server.user.domain.User;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.UUID;

/**
 * A user's note on a catalog exercise. A user has at most one note on each exercise. The note has a random ID, as
 * other synced rows do, and sync checks the pair of user and exercise when a note is created.
 * <p>
 * A note is never deleted while its user exists: clearing a note stores null and keeps the row.
 */
@Entity
@Table(name = "exercise_notes", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "exercise_key"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ExerciseNote extends VersionedEntity {

    public static final int MAX_NOTE_LENGTH = 500;

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Column(nullable = false, updatable = false, columnDefinition = "text",
            check = @CheckConstraint(constraint = "length(trim(exercise_key)) > 0"))
    private String exerciseKey;

    @Column(columnDefinition = "text", check = @CheckConstraint(constraint = "length(trim(note)) between 1 and 500"))
    private @Nullable String note;

    public ExerciseNote(@NonNull UUID id, @NonNull User user, @NonNull String exerciseKey, @Nullable String note) {
        this.id = id;
        this.user = user;
        this.exerciseKey = exerciseKey;
        this.note = note;
    }

    /** Replaces the note. Null clears it. */
    public void changeNote(@Nullable String note) {
        this.note = note;
    }
}
