package com.liftcode.liftcode_server.setting.domain;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import jakarta.annotation.Nullable;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

import static jakarta.persistence.FetchType.LAZY;

/**
 * A user's statistics preferences. A user has at most one. The setting has a random ID, as other synced rows do, and
 * sync checks that the user has no other setting when one is created.
 * <p>
 * The favorites are a JSON array in the order the user chose them. SQL null means the user has not chosen any, and an
 * empty array that the user removed every favorite.
 */
@Entity
@Table(name = "statistics_settings")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StatisticsSetting extends VersionedEntity {

    @Id
    private UUID id;

    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb",
            check = @CheckConstraint(constraint = "jsonb_typeof(favorites_json) = 'array'"))
    private String favoritesJson;

    public StatisticsSetting(
            @NonNull UUID id,
            @NonNull User user,
            @Nullable String favoritesJson) {
        this.id = id;
        this.user = user;
        this.favoritesJson = favoritesJson;
    }

    public void changeFavoritesJson(@Nullable String favoritesJson) {
        this.favoritesJson = favoritesJson;
    }
}
