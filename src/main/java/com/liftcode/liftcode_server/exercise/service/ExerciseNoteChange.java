package com.liftcode.liftcode_server.exercise.service;

import com.liftcode.liftcode_server.exercise.domain.ExerciseNote;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

/**
 * A pushed exercise note change that {@link ExerciseNoteSyncHandler#parse} has validated,
 * with its values read into a typed record. A note has no delete: clearing it is an update to null.
 */
sealed interface ExerciseNoteChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements ExerciseNoteChange {}

    /** A create may have a null note, when the user clears a note before it reaches the server. */
    record CreationValues(String exerciseKey, @Nullable String note) {}

    record Update(PushChange pushChange, UpdateValues parsedValues) implements ExerciseNoteChange {}

    /** The exercise key is part of the note's ID, so an update sends only the note. */
    record UpdateValues(@Nullable String note) {

        static UpdateValues of(ExerciseNote note) {
            return new UpdateValues(note.getNote());
        }
    }
}
