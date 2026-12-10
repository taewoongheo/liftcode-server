package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import jakarta.annotation.Nullable;

import java.util.UUID;

/**
 * A pushed workout exercise change that {@link WorkoutExerciseSyncHandler#parse} has validated,
 * with its values read into a typed record.
 */
sealed interface WorkoutExerciseChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements WorkoutExerciseChange {}

    record CreationValues(UUID workoutId, String exerciseKey, String sortKey, SupersetPartner supersetWith) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements WorkoutExerciseChange {}

    /**
     * An exercise cannot move to another workout, so an update has no {@code workoutId}.
     * A new {@code exerciseKey} swaps the exercise and keeps its sets.
     */
    record UpdateValues(
            @Nullable String sortKey, @Nullable String exerciseKey, @Nullable SupersetPartner supersetWith) {}

    record Deletion(PushChange pushChange) implements WorkoutExerciseChange {}
}
