package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;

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
     * An update sends every field but {@code workoutId} and {@code exerciseKey}, since an exercise cannot move to
     * another workout or become another exercise. A client swaps an exercise by deleting it and creating another one.
     */
    record UpdateValues(String sortKey, SupersetPartner supersetWith) {

        static UpdateValues of(WorkoutExercise exercise) {
            return new UpdateValues(exercise.getSortKey(), exercise.getSupersetWith());
        }
    }

    record Deletion(PushChange pushChange) implements WorkoutExerciseChange {}
}
