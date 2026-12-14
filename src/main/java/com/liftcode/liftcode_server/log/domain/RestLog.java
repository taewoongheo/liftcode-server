package com.liftcode.liftcode_server.log.domain;

import com.liftcode.liftcode_server.user.domain.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.NonNull;

import java.time.Instant;
import java.util.UUID;

/** A completed rest day of a program. */
@Entity
@DiscriminatorValue("REST")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RestLog extends TrainingLog {

    public RestLog(UUID id, User user, Instant startedAt, Instant completedAt, @NonNull ProgramSnapshot programSnapshot) {
        super(id, user, startedAt, completedAt, programSnapshot);
    }
}
