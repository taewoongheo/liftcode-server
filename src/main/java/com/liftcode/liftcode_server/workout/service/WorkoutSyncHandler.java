package com.liftcode.liftcode_server.workout.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.program.repository.ProgramItemRepository;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.Workout;
import com.liftcode.liftcode_server.workout.dto.WorkoutState;
import com.liftcode.liftcode_server.workout.repository.WorkoutRepository;
import com.liftcode.liftcode_server.workout.service.WorkoutChange.Creation;
import com.liftcode.liftcode_server.workout.service.WorkoutChange.CreationValues;
import com.liftcode.liftcode_server.workout.service.WorkoutChange.Deletion;
import com.liftcode.liftcode_server.workout.service.WorkoutChange.Update;
import com.liftcode.liftcode_server.workout.service.WorkoutChange.UpdateValues;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;

/**
 * Handles {@code WORKOUT} for sync.
 * <p>
 * A workout belongs to one program item, which may be created in the same operation, so the handler checks
 * the item when it applies the workout. {@link SyncService} applies program items before workouts, so the item
 * is saved by then. A missing item or another user's item fails the push with 400. An item that already has
 * another device's workout is a conflict, found in {@link #findConflicts} before anything is applied.
 * <p>
 * Deleting a program deletes its items' workouts in the database without a {@code DELETE} for each workout.
 * A client deletes a workout on its own only when it removes the workout from one item, which keeps the item.
 * Deleting a workout deletes its exercises and sets with it. {@link SyncService} calls the handler inside
 * its transaction.
 */
@Component
@RequiredArgsConstructor
class WorkoutSyncHandler implements SyncHandler {

    private final WorkoutRepository workoutRepository;
    private final ProgramItemRepository programItemRepository;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return WORKOUT;
    }

    @Override
    public WorkoutChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
                requireValidWorkoutName(parsedValues.name());
                return new Creation(pushChange, parsedValues);
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                UpdateValues parsedValues = valuesReader.readPartial(pushChange.values(), UpdateValues.class);
                if (parsedValues.name() != null) {
                    requireValidWorkoutName(parsedValues.name());
                }
                return new Update(pushChange, parsedValues);
            }
            case DELETE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "A delete must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                if (pushChange.values() != null) {
                    throw new InvalidRequestException(
                            "A delete must not have values: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                return new Deletion(pushChange);
            }
            case null, default -> throw new InvalidRequestException(
                    "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
        }
    }

    /** Matches the database check, which trims only spaces. */
    private static void requireValidWorkoutName(String name) {
        String trimmed = name.replaceAll("^ +| +$", "");
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < 1 || length > Workout.MAX_NAME_LENGTH) {
            throw new InvalidRequestException(
                    "Field 'name' must be 1 to %d characters long without surrounding spaces"
                            .formatted(Workout.MAX_NAME_LENGTH));
        }
    }

    /**
     * Returns a conflict for each created workout ID that the user already has, as program creates do,
     * and for each updated or deleted workout whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> workoutIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, Workout> existingWorkouts = workoutRepository.findAllById(workoutIds).stream()
                .collect(Collectors.toMap(Workout::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            Workout existing = existingWorkouts.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(WORKOUT, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Workout not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(WORKOUT, existing.getId(), existing.getVersion()));
            }
        }
        if (!conflicts.isEmpty()) {
            return conflicts;
        }
        return findItemsWithWorkout(user, changes);
    }

    /**
     * Two devices can turn the same rest day into a workout day while offline, so a create for an item that has a
     * stored workout is a conflict on that workout. A workout that the operation deletes does not count.
     */
    private List<ResourceVersion> findItemsWithWorkout(User user, List<ParsedChange> changes) {
        Set<UUID> changedIds = changes.stream().map(change -> change.pushChange().resourceId()).collect(Collectors.toSet());
        Set<UUID> itemIds = new LinkedHashSet<>();
        for (ParsedChange change : changes) {
            if (change instanceof Creation creation) {
                itemIds.add(creation.parsedValues().programItemId());
            }
        }
        if (itemIds.isEmpty()) {
            return List.of();
        }
        return workoutRepository.findAllForItems(user, itemIds).stream()
                .filter(workout -> !changedIds.contains(workout.getId()))
                .map(workout -> new ResourceVersion(WORKOUT, workout.getId(), workout.getVersion()))
                .toList();
    }

    @Override
    public SyncChange apply(User user, ParsedChange change) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                CreationValues parsedValues = creation.parsedValues();

                ProgramItem item = findOwnedProgramItem(user, parsedValues.programItemId());

                Workout workout = workoutRepository.save(
                        new Workout(pushChange.resourceId(), user, item, parsedValues.name()));

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        workout.getVersion(),
                        valuesReader.toValues(parsedValues));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                UpdateValues parsedValues = update.parsedValues();

                Workout workout = workoutRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException("Workout not found: " + pushChange.resourceId()));
                if (parsedValues.name() != null) {
                    workout.changeName(parsedValues.name());
                }
                // The version is incremented at flush, and an unchanged name leaves it as it was.
                workoutRepository.flush();

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        workout.getVersion(),
                        valuesReader.toValues(parsedValues));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                workoutRepository.deleteById(pushChange.resourceId());

                return new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null);
            }
            default -> throw new IllegalArgumentException(
                    "Not a workout change: " + change.pushChange().resourceType());
        }
    }

    /** Returns the user's program item, including one created earlier in the same operation. */
    private ProgramItem findOwnedProgramItem(User user, UUID itemId) {
        ProgramItem item = programItemRepository.findById(itemId)
                .orElseThrow(() -> new InvalidRequestException("Program item not found: " + itemId));
        if (!item.getProgram().getUser().getId().equals(user.getId())) {
            throw new InvalidRequestException("Resource belongs to another user: " + PROGRAM_ITEM + " " + itemId);
        }
        return item;
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have reused a deleted ID.
        return workoutRepository.findAllById(resourceIds).stream()
                .filter(workout -> isOwnedBy(workout, user))
                .map(workout -> PullResource.existing(
                        WORKOUT,
                        workout.getId(),
                        workout.getVersion(),
                        new WorkoutState(workout.getProgramItem().getId(), workout.getName())))
                .toList();
    }

    private static void requireOwnedBy(Workout workout, User user) {
        if (!isOwnedBy(workout, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + WORKOUT + " " + workout.getId());
        }
    }

    private static boolean isOwnedBy(Workout workout, User user) {
        return workout.getUser().getId().equals(user.getId());
    }
}
