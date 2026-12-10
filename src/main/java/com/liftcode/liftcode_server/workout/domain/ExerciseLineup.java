package com.liftcode.liftcode_server.workout.domain;

import jakarta.annotation.Nullable;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The exercises of one workout in sort order, and the rules they keep together: a workout has each exercise once,
 * and a superset is two adjacent exercises, the front one {@code NEXT} and the back one {@code PREVIOUS}.
 * <p>
 * The rules span several exercises, so no exercise can check them on its own. A lineup can hold the exercises
 * as they are stored or as a change would leave them, so a rule can be checked before the change is made.
 */
public final class ExerciseLineup {

    /** An exercise's place in a workout. */
    public record Slot(UUID exerciseId, String exerciseKey, String sortKey, SupersetPartner supersetWith) {

        public static Slot of(WorkoutExercise exercise) {
            return new Slot(exercise.getId(), exercise.getExerciseKey(), exercise.getSortKey(),
                    exercise.getSupersetWith());
        }

        /** Returns this slot with each given value, keeping the current one where a value is null. */
        public Slot with(@Nullable String exerciseKey, @Nullable String sortKey,
                         @Nullable SupersetPartner supersetWith) {
            return new Slot(
                    exerciseId,
                    exerciseKey != null ? exerciseKey : this.exerciseKey,
                    sortKey != null ? sortKey : this.sortKey,
                    supersetWith != null ? supersetWith : this.supersetWith);
        }
    }

    private final List<Slot> slots;

    /** Sorts the slots by {@code sortKey}, the order the workout shows its exercises in. */
    public ExerciseLineup(Collection<Slot> slots) {
        // The database orders sort keys byte by byte (collation "C"). Canonical keys are ASCII, so String order
        // is the same.
        this.slots = slots.stream()
                .sorted(Comparator.comparing(Slot::sortKey))
                .toList();
    }

    /** Returns, for each exercise that the workout has more than once, the IDs of its exercises by exercise key. */
    public Map<String, List<UUID>> repeatedExercises() {
        Map<String, List<UUID>> byExerciseKey = slots.stream()
                .collect(Collectors.groupingBy(Slot::exerciseKey, LinkedHashMap::new,
                        Collectors.mapping(Slot::exerciseId, Collectors.toList())));
        byExerciseKey.values().removeIf(exerciseIds -> exerciseIds.size() == 1);
        return byExerciseKey;
    }

    /**
     * Returns both exercises of each broken superset link: a {@code NEXT} not followed by a {@code PREVIOUS}, or a
     * {@code PREVIOUS} not preceded by a {@code NEXT}. An exercise moved between a pair, or a partner unlinked or
     * moved away, breaks a link.
     */
    public List<UUID> brokenSupersetLinks() {
        Set<UUID> broken = new LinkedHashSet<>();
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            Slot previous = i > 0 ? slots.get(i - 1) : null;
            Slot next = i + 1 < slots.size() ? slots.get(i + 1) : null;

            if (slot.supersetWith() == SupersetPartner.NEXT
                    && (next == null || next.supersetWith() != SupersetPartner.PREVIOUS)) {
                broken.add(slot.exerciseId());
                if (next != null) {
                    broken.add(next.exerciseId());
                }
            }
            if (slot.supersetWith() == SupersetPartner.PREVIOUS
                    && (previous == null || previous.supersetWith() != SupersetPartner.NEXT)) {
                broken.add(slot.exerciseId());
                if (previous != null) {
                    broken.add(previous.exerciseId());
                }
            }
        }
        return List.copyOf(broken);
    }
}
