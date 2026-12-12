package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.workout.domain.Workout;

import java.util.UUID;

/**
 * A pushed workout change that {@link WorkoutSyncHandler#parse} has validated,
 * with its values read into a typed record.
 */
sealed interface WorkoutChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements WorkoutChange {}

    /** A workout's exercises and sets are separate resources, so a create carries only the workout's own fields. */
    record CreationValues(UUID programItemId, String name) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements WorkoutChange {}

    /** An update sends every field but {@code programItemId}, since a workout cannot move to another program item. */
    record UpdateValues(String name) {

        static UpdateValues of(Workout workout) {
            return new UpdateValues(workout.getName());
        }
    }

    record Deletion(PushChange pushChange) implements WorkoutChange {}
}
