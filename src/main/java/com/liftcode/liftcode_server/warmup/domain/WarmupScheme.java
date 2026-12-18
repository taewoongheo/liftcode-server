package com.liftcode.liftcode_server.warmup.domain;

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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A user's warmup steps for one catalog exercise. A user has at most one scheme for each exercise. A scheme has a
 * random ID, as other synced rows do, and sync checks the pair of user and exercise key when one is created. The user's
 * default for every other exercise is a {@link WarmupDefaultScheme}.
 * <p>
 * Resetting a scheme deletes it. The app then uses the user's default, or its built-in steps when the user has none.
 */
@Entity
@Table(name = "warmup_schemes",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "exercise_key"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class WarmupScheme extends VersionedEntity {

    /** The steps a scheme has at most, so that applying it once adds no more warm-ups than a log may hold. */
    public static final int MAX_STEPS = 10;

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Column(nullable = false, updatable = false,
            check = @CheckConstraint(constraint = "length(trim(exercise_key)) > 0"))
    private String exerciseKey;

    @ElementCollection
    @BatchSize(size = 100)
    @CollectionTable(name = "warmup_steps", joinColumns = @JoinColumn(name = "scheme_id"),
            indexes = @Index(name = "warmup_steps_scheme_id_idx", columnList = "scheme_id"))
    @OrderColumn(name = "position", nullable = false, columnDefinition = "integer check (position >= 0)")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private List<WarmupStep> steps = new ArrayList<>();

    public WarmupScheme(@NonNull UUID id, @NonNull User user, @NonNull String exerciseKey, List<WarmupStep> steps) {
        if (exerciseKey.isBlank()) {
            throw new IllegalArgumentException("Exercise key must not be blank");
        }
        this.id = id;
        this.user = user;
        this.exerciseKey = exerciseKey;
        replaceSteps(steps);
    }

    public List<WarmupStep> getSteps() {
        return List.copyOf(steps);
    }

    /**
     * Replaces the steps. Steps equal to the stored ones leave the collection untouched, so the scheme is not marked
     * dirty and its version stays as it was.
     */
    public void replaceSteps(List<WarmupStep> steps) {
        WarmupStep.replace(this.steps, steps);
    }
}
