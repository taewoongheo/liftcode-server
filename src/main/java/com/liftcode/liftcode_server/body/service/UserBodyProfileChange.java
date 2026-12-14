package com.liftcode.liftcode_server.body.service;

import com.liftcode.liftcode_server.body.domain.UserBodyProfile;
import com.liftcode.liftcode_server.body.domain.UserBodyProfile.Sex;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

/**
 * A pushed body profile change that {@link UserBodyProfileSyncHandler#parse} has validated, with its values read into
 * a typed record.
 */
sealed interface UserBodyProfileChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements UserBodyProfileChange {}

    record Update(PushChange pushChange, Values parsedValues) implements UserBodyProfileChange {}

    record Deletion(PushChange pushChange) implements UserBodyProfileChange {}

    /** A create and an update send every field. All are set, or all are null for a profile not filled in. */
    record Values(@Nullable Sex sex, @Nullable Integer birthYear, @Nullable Double heightCm, @Nullable Double weightKg) {

        static Values of(UserBodyProfile profile) {
            return new Values(profile.getSex(), profile.getBirthYear(), profile.getHeightCm(), profile.getWeightKg());
        }
    }
}
