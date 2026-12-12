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

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.UUID;

/**
 * A user's note on a catalog exercise. Every device derives the same ID for the same user and exercise
 * ({@link #syncId}), so notes that two devices write offline for one exercise are one resource.
 * <p>
 * A note is never deleted while its user exists: clearing a note stores null and keeps the row.
 */
@Entity
@Table(name = "exercise_notes", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "exercise_key"}),
        check = @CheckConstraint(name = "exercise_note_sync_id",
                constraint = "id = md5(user_id::text || ':exercise_notes:' || exercise_key)::uuid"))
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

    /**
     * Returns the ID that the client derives for this user's note on the exercise, and that the table's check
     * requires: the MD5 digest of {@code "{userId}:exercise_notes:{exerciseKey}"} read as a UUID, without the
     * version bits that {@link UUID#nameUUIDFromBytes} would set.
     */
    public static UUID syncId(UUID userId, String exerciseKey) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5")
                    .digest((userId + ":exercise_notes:" + exerciseKey).getBytes(StandardCharsets.UTF_8));
            ByteBuffer bytes = ByteBuffer.wrap(digest);
            return new UUID(bytes.getLong(), bytes.getLong());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 is not available", e);
        }
    }

    /** Replaces the note. Null clears it. */
    public void changeNote(@Nullable String note) {
        this.note = note;
    }
}
