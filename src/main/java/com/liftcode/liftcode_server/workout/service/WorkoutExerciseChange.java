package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

import java.util.UUID;

/**
 * A pushed workout exercise change that {@link WorkoutExerciseSyncHandler#parse} has validated,
 * with its values read into a typed record.
 */
sealed interface WorkoutExerciseChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements WorkoutExerciseChange {}

    record CreationValues(UUID workoutId, String exerciseKey, String sortKey, Boolean supersetWithNext) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements WorkoutExerciseChange {}

    /**
     * The ID is derived from the workout and the exercise key, so an update has neither {@code workoutId}
     * nor {@code exerciseKey}.
     */
    record UpdateValues(@Nullable String sortKey, @Nullable Boolean supersetWithNext) {}

    record Deletion(PushChange pushChange) implements WorkoutExerciseChange {}
}
