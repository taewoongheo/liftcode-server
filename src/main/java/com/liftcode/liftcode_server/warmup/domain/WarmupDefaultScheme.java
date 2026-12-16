package com.liftcode.liftcode_server.warmup.domain;

import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import com.liftcode.liftcode_server.user.domain.User;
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

import static jakarta.persistence.FetchType.LAZY;

/**
 * A user's default warmup steps, for every exercise without its own {@link WarmupScheme}. A user has at most one. The
 * default has a random ID, as other synced rows do, and sync checks that the user has no other default when one is
 * created.
 * <p>
 * Resetting the default deletes it. The app then uses its built-in steps.
 */
@Entity
@Table(name = "warmup_default_schemes")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Getter
public class WarmupDefaultScheme extends VersionedEntity {

    @Id
    private UUID id;

    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @ElementCollection
    @CollectionTable(name = "warmup_default_steps", joinColumns = @JoinColumn(name = "scheme_id"),
            indexes = @Index(name = "warmup_default_steps_scheme_id_idx", columnList = "scheme_id"))
    @OrderColumn(name = "position", nullable = false, columnDefinition = "integer check (position >= 0)")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private List<WarmupStep> steps = new ArrayList<>();

    public WarmupDefaultScheme(@NonNull UUID id, @NonNull User user, List<WarmupStep> steps) {
        this.id = id;
        this.user = user;
        replaceSteps(steps);
    }

    public List<WarmupStep> getSteps() {
        return List.copyOf(steps);
    }

    /**
     * Replaces the steps. Steps equal to the stored ones leave the collection untouched, so the default is not marked
     * dirty and its version stays as it was.
     */
    public void replaceSteps(List<WarmupStep> steps) {
        WarmupStep.replace(this.steps, steps);
    }
}
