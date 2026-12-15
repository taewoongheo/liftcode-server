package com.liftcode.liftcode_server.log.domain;

import com.liftcode.liftcode_server.user.domain.User;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.NonNull;

import java.time.Instant;
import java.util.UUID;

/** A completed rest day of a program. A rest day has no start, only the time the user completed it. */
@Entity
@DiscriminatorValue("REST")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RestLog extends TrainingLog {

    public RestLog(UUID id, User user, Instant completedAt, @NonNull ProgramSnapshot programSnapshot) {
        super(id, user, completedAt, programSnapshot);
    }
}
