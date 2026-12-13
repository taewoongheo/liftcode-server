package com.liftcode.liftcode_server.setting.domain;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;

/**
 * A user's rest time for one exercise category. A user has at most one override for each category. The override has a
 * random ID, as other synced rows do, and sync checks the pair of user and category when one is created.
 * <p>
 * A null duration clears the override, and zero turns the wait off.
 */
@Entity
@Table(name = "rest_timer_category_overrides", uniqueConstraints = @UniqueConstraint(
        columnNames = {"user_id", "category"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RestTimerCategoryOverride extends VersionedEntity {

    @Id
    private UUID id;

    public RestTimerCategoryOverride(
            @NonNull UUID id,
            @NonNull User user,
            @NonNull RestTimerCategory category,
            @Nullable Integer duration) {
        this.id = id;
        this.user = user;
        this.category = category;
        this.duration = duration;
    }

    @ManyToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private RestTimerCategory category;

    @Column(check = @CheckConstraint(constraint = "duration >= 0"))
    private Integer duration;

    /** Replaces the rest time in seconds. Null clears the override. */
    public void changeDuration(@Nullable Integer duration) {
        this.duration = duration;
    }
}
