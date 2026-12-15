package com.liftcode.liftcode_server.program.domain;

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

import static jakarta.persistence.FetchType.LAZY;

/**
 * The program a user is following. A user has at most one selection, because {@code user_id} is unique.
 * <p>
 * The program is null when none is selected. Deleting the program empties it in the database and keeps the row and its
 * version, so a device that selected another program while it was offline can still push that change.
 */
@Entity
@Table(name = "program_selections")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ProgramSelection extends VersionedEntity {

    @Id
    private UUID id;

    @OneToOne(fetch = LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private User user;

    @OneToOne(fetch = LAZY)
    @JoinColumn(name = "program_id", unique = true)
    @OnDelete(action = OnDeleteAction.SET_NULL)
    private Program program;

    public ProgramSelection(@NonNull UUID id, @NonNull User user, @Nullable Program program) {
        this.id = id;
        this.user = user;
        this.program = program;
    }

    public void select(@Nullable Program program) {
        this.program = program;
    }
}
