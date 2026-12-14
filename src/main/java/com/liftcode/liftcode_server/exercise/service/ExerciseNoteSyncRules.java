package com.liftcode.liftcode_server.exercise.service;

import com.liftcode.liftcode_server.exercise.domain.ExerciseNote;
import com.liftcode.liftcode_server.exercise.repository.ExerciseNoteRepository;
import com.liftcode.liftcode_server.exercise.service.ExerciseNoteChange.Creation;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.RuleConflicts;
import com.liftcode.liftcode_server.sync.service.SyncRules;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.EXERCISE_NOTE;

/**
 * Checks, for {@link SyncService}, that a user has at most one note on each exercise, on the state an operation would
 * leave.
 * <p>
 * A note has a random ID, so two devices that each write a note for one exercise offline push two IDs. A create for an
 * exercise that has a stored note is a conflict on that note, and the device keeps the note that reached the server
 * first. An operation that creates two notes for one exercise by itself is rejected. A note's exercise never changes
 * and a note is never deleted, so only creates can break the rule.
 */
@Component
@RequiredArgsConstructor
class ExerciseNoteSyncRules implements SyncRules {

    private final ExerciseNoteRepository exerciseNoteRepository;

    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        Map<String, List<UUID>> notesByExercise = new LinkedHashMap<>();
        for (ParsedChange change : changes) {
            if (change instanceof Creation creation) {
                notesByExercise.computeIfAbsent(creation.parsedValues().exerciseKey(), key -> new ArrayList<>())
                        .add(creation.pushChange().resourceId());
            }
        }
        if (notesByExercise.isEmpty()) {
            return List.of();
        }

        RuleConflicts ruleConflicts = new RuleConflicts(changes);
        for (ExerciseNote stored : exerciseNoteRepository.findAllByUserAndExerciseKeyIn(user, notesByExercise.keySet())) {
            ruleConflicts.addStored(EXERCISE_NOTE, stored.getId(), stored.getVersion());
            notesByExercise.get(stored.getExerciseKey()).add(stored.getId());
        }
        notesByExercise.forEach((exerciseKey, noteIds) -> {
            if (noteIds.size() > 1) {
                ruleConflicts.add("More than one note on exercise " + exerciseKey, EXERCISE_NOTE, noteIds);
            }
        });
        return ruleConflicts.toList();
    }
}
