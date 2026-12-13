package com.liftcode.liftcode_server.gym.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.service.ExerciseCatalog;
import com.liftcode.liftcode_server.gym.domain.Gym;
import com.liftcode.liftcode_server.gym.dto.GymState;
import com.liftcode.liftcode_server.gym.repository.GymRepository;
import com.liftcode.liftcode_server.gym.service.GymChange.Creation;
import com.liftcode.liftcode_server.gym.service.GymChange.Deletion;
import com.liftcode.liftcode_server.gym.service.GymChange.Update;
import com.liftcode.liftcode_server.gym.service.GymChange.Values;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.StoredParents;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM;

/**
 * Handles {@code GYM} for sync. A gym holds its name and the equipment and exercises available in it. Each
 * equipment's weight setting is a separate resource, {@code GYM_EQUIPMENT_WEIGHT_SETTING}, so a change to a weight
 * setting and a change to the gym do not conflict.
 * <p>
 * Every equipment and exercise ID must be in the server's catalogs. Equipment may be removed while its weight setting
 * stays, as the app keeps the setting for when the equipment is added again.
 * <p>
 * Deleting a gym deletes its weight settings in the database without a {@code DELETE} for each setting.
 * The server does not keep a user from deleting their last gym.
 */
@Component
@RequiredArgsConstructor
class GymSyncHandler implements SyncHandler {

    private final GymRepository gymRepository;
    private final ExerciseCatalog exerciseCatalog;
    private final EquipmentCatalog equipmentCatalog;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return GYM;
    }

    @Override
    public GymChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                return new Creation(pushChange, readValues(pushChange));
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                return new Update(pushChange, readValues(pushChange));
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

    private Values readValues(PushChange pushChange) {
        Values values = valuesReader.readAll(pushChange.values(), Values.class);
        return new Values(
                trimGymName(values.name()),
                catalogIds("equipmentIds", values.equipmentIds(),
                        id -> equipmentCatalog.findWeightMethods(id).isPresent(), "Equipment not in the catalog: "),
                catalogIds("exerciseIds", values.exerciseIds(),
                        id -> exerciseCatalog.findTrackingType(id).isPresent(), "Exercise not in the catalog: "));
    }

    /**
     * Returns the name without surrounding spaces, which is what the server stores and records, and rejects one that
     * is too short or too long. Matches the database check, which trims only spaces.
     */
    private static String trimGymName(String name) {
        String trimmed = StringUtils.trimTrailingCharacter(StringUtils.trimLeadingCharacter(name, ' '), ' ');
        int length = trimmed.codePointCount(0, trimmed.length());
        if (length < 1 || length > Gym.MAX_NAME_LENGTH) {
            throw new InvalidRequestException(
                    "Field 'name' must be 1 to %d characters long without surrounding spaces"
                            .formatted(Gym.MAX_NAME_LENGTH));
        }
        return trimmed;
    }

    /** Returns the IDs sorted, and rejects a missing, repeated or unknown one. */
    private static List<String> catalogIds(String field, List<String> ids, Predicate<String> known, String unknownMessage) {
        Set<String> seen = new HashSet<>();
        for (String id : ids) {
            if (id == null) {
                throw new InvalidRequestException("Missing or invalid value for field '%s'".formatted(field));
            }
            if (!seen.add(id)) {
                throw new InvalidRequestException("Duplicate value in field '%s': %s".formatted(field, id));
            }
            if (!known.test(id)) {
                throw new InvalidRequestException(unknownMessage + id);
            }
        }
        return Values.sorted(ids);
    }

    /**
     * Returns a conflict for each created gym ID that the user already has, and for each updated or deleted gym whose
     * base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> gymIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, Gym> existingGyms = gymRepository.findAllById(gymIds).stream()
                .collect(Collectors.toMap(Gym::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            Gym existing = existingGyms.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(GYM, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Gym not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(GYM, existing.getId(), existing.getVersion()));
            }
        }
        return conflicts;
    }

    @Override
    public Optional<SyncChange> apply(User user, ParsedChange change, StoredParents storedParents) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                Values parsedValues = creation.parsedValues();

                Gym gym = new Gym(pushChange.resourceId(), user, parsedValues.name());
                gym.replaceEquipmentIds(parsedValues.equipmentIds());
                gym.replaceExerciseIds(parsedValues.exerciseIds());
                gymRepository.save(gym);

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        gym.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                Values parsedValues = update.parsedValues();

                Gym gym = gymRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException("Gym not found: " + pushChange.resourceId()));
                Values storedValues = Values.of(gym);
                gym.changeName(parsedValues.name());
                gym.replaceEquipmentIds(parsedValues.equipmentIds());
                gym.replaceExerciseIds(parsedValues.exerciseIds());
                // The version is incremented at flush, also for a change to the ID sets alone, and an unchanged gym
                // leaves it as it was.
                gymRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        gym.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                // The database deletes the gym's weight settings through ON DELETE CASCADE.
                gymRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException("Not a gym change: " + change.pushChange().resourceType());
        }
    }

    @Override
    public Set<UUID> findStoredIds(Collection<UUID> ids) {
        return gymRepository.findAllById(ids).stream().map(Gym::getId).collect(Collectors.toSet());
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return gymRepository.findAllById(resourceIds).stream()
                .filter(gym -> isOwnedBy(gym, user))
                .map(gym -> {
                    Values values = Values.of(gym);
                    return PullResource.existing(GYM, gym.getId(), gym.getVersion(),
                            new GymState(values.name(), values.equipmentIds(), values.exerciseIds()));
                })
                .toList();
    }

    private static void requireOwnedBy(Gym gym, User user) {
        if (!isOwnedBy(gym, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + GYM + " " + gym.getId());
        }
    }

    private static boolean isOwnedBy(Gym gym, User user) {
        return gym.getUser().getId().equals(user.getId());
    }
}
