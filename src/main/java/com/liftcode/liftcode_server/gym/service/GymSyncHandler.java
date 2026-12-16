package com.liftcode.liftcode_server.gym.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.service.ExerciseCatalog;
import com.liftcode.liftcode_server.gym.domain.Gym;
import com.liftcode.liftcode_server.gym.domain.GymSelection;
import com.liftcode.liftcode_server.gym.dto.GymSelectionState;
import com.liftcode.liftcode_server.gym.dto.GymState;
import com.liftcode.liftcode_server.gym.repository.GymRepository;
import com.liftcode.liftcode_server.gym.repository.GymSelectionRepository;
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
import com.liftcode.liftcode_server.sync.service.ResourceKey;
import com.liftcode.liftcode_server.sync.service.StoredParents;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import jakarta.annotation.Nullable;
import jakarta.persistence.EntityManager;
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
import java.util.stream.Stream;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM_SELECTION;

/**
 * Handles {@code GYM} for sync. A gym holds its name and the equipment and exercises available in it. Each
 * equipment's weight setting is a separate resource, {@code GYM_EQUIPMENT_WEIGHT_SETTING}, so a change to a weight
 * setting and a change to the gym do not conflict.
 * <p>
 * Every equipment and exercise ID must be in the server's catalogs. Equipment may be removed while its weight setting
 * stays, as the app keeps the setting for when the equipment is added again.
 * <p>
 * Deleting a gym deletes its weight settings in the database without a {@code DELETE} for each setting, and empties
 * the user's {@code GYM_SELECTION} when it selects the gym.
 * The server does not keep a user from deleting their last gym.
 * <p>
 * Also handles {@code GYM_SELECTION}, the user's default gym. A user has at most one selection, which
 * {@link GymSyncRules} checks when one is created. The selected gym may be created in the same operation. Deleting
 * it empties the selection in the database without a change of its own: each device empties its selection when it
 * receives the gym's {@code DELETE}.
 */
@Component
@RequiredArgsConstructor
class GymSyncHandler implements SyncHandler {

    private final GymRepository gymRepository;
    private final GymSelectionRepository selectionRepository;
    private final EntityManager entityManager;
    private final ExerciseCatalog exerciseCatalog;
    private final EquipmentCatalog equipmentCatalog;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return GYM;
    }

    @Override
    public Set<SyncResourceType> resourceTypes() {
        return Set.of(GYM, GYM_SELECTION);
    }

    @Override
    public ParsedChange parse(PushChange pushChange) {
        boolean isSelection = pushChange.resourceType() == GYM_SELECTION;
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                if (isSelection) {
                    return new GymSelectionChange.Creation(
                            pushChange, valuesReader.readAll(pushChange.values(), GymSelectionChange.Values.class));
                }
                return new Creation(pushChange, readValues(pushChange));
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                if (isSelection) {
                    return new GymSelectionChange.Update(
                            pushChange, valuesReader.readAll(pushChange.values(), GymSelectionChange.Values.class));
                }
                return new Update(pushChange, readValues(pushChange));
            }
            case DELETE -> {
                if (isSelection) {
                    // Selecting none is an update, so a selection is never deleted.
                    throw new InvalidRequestException(
                            "Unsupported change: " + pushChange.resourceType() + " " + pushChange.changeKind());
                }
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
     * Returns a conflict for each created ID that the user already has, and for each updated or deleted row whose base
     * version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        SyncResourceType type = changes.getFirst().pushChange().resourceType();
        List<UUID> ids = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, StoredRow> storedRows = findStoredRows(type, ids);

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            StoredRow stored = storedRows.get(pushChange.resourceId());
            if (stored == null) {
                if (pushChange.changeKind() == CREATE) {
                    continue;
                }
                throw new InvalidRequestException(
                        (type == GYM ? "Gym" : "Gym selection") + " not found: " + pushChange.resourceId());
            }
            requireOwnedBy(user, stored.user(), type, stored.id());
            if (pushChange.changeKind() == CREATE || stored.version() != pushChange.baseVersion()) {
                conflicts.add(new ResourceVersion(type, stored.id(), stored.version()));
            }
        }
        return conflicts;
    }

    /** What {@link #findConflicts} needs of a stored gym or selection. */
    private record StoredRow(UUID id, User user, int version) {}

    private Map<UUID, StoredRow> findStoredRows(SyncResourceType type, List<UUID> ids) {
        Stream<StoredRow> rows = type == GYM
                ? gymRepository.findAllById(ids).stream()
                        .map(gym -> new StoredRow(gym.getId(), gym.getUser(), gym.getVersion()))
                : selectionRepository.findAllById(ids).stream()
                        .map(selection -> new StoredRow(selection.getId(), selection.getUser(), selection.getVersion()));
        return rows.collect(Collectors.toMap(StoredRow::id, Function.identity()));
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
                // The database deletes the gym's weight settings through ON DELETE CASCADE, and empties a selection of
                // the gym. Hibernate refuses to delete a gym that a loaded selection references, so the selection is
                // detached and read again when it is next used.
                selectionRepository.findByUser(user).ifPresent(entityManager::detach);
                gymRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            case GymSelectionChange.Creation creation -> {
                PushChange pushChange = creation.pushChange();
                UUID gymId = creation.parsedValues().gymId();
                if (storedParents.isDeleted(GYM, gymId, gymRepository)) {
                    return Optional.empty();
                }

                GymSelection selection = selectionRepository.save(
                        new GymSelection(pushChange.resourceId(), user, findSelectedGym(user, gymId)));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        selection.getVersion(),
                        valuesReader.toValues(creation.parsedValues())));
            }
            case GymSelectionChange.Update update -> {
                PushChange pushChange = update.pushChange();
                UUID gymId = update.parsedValues().gymId();
                if (storedParents.isDeleted(GYM, gymId, gymRepository)) {
                    return Optional.empty();
                }

                GymSelection selection = selectionRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Gym selection not found: " + pushChange.resourceId()));
                GymSelectionChange.Values storedValues = GymSelectionChange.Values.of(selection);
                selection.select(findSelectedGym(user, gymId));
                // The version is incremented at flush, and an unchanged selection leaves it as it was.
                selectionRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        selection.getVersion(),
                        valuesReader.toChangedValues(storedValues, update.parsedValues())));
            }
            default -> throw new IllegalArgumentException("Not a gym change: " + change.pushChange().resourceType());
        }
    }

    /** Returns the gym to select, including one created earlier in the same operation, or null for none. */
    private @Nullable Gym findSelectedGym(User user, @Nullable UUID gymId) {
        if (gymId == null) {
            return null;
        }
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> new InvalidRequestException("Gym not found: " + gymId));
        requireOwnedBy(user, gym.getUser(), GYM, gymId);
        return gym;
    }

    @Override
    public List<ResourceKey> parentsOf(ParsedChange change) {
        UUID gymId = switch (change) {
            case GymSelectionChange.Creation creation -> creation.parsedValues().gymId();
            case GymSelectionChange.Update update -> update.parsedValues().gymId();
            default -> null;
        };
        return gymId == null ? List.of() : List.of(new ResourceKey(GYM, gymId));
    }

    @Override
    public Set<UUID> findStoredIds(Collection<UUID> ids) {
        return gymRepository.findAllById(ids).stream().map(Gym::getId).collect(Collectors.toSet());
    }

    @Override
    public List<UUID> findIds(User user) {
        return gymRepository.findIds(user);
    }

    @Override
    public List<UUID> findIds(User user, SyncResourceType resourceType) {
        return resourceType == GYM ? findIds(user) : selectionRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return gymRepository.findAllById(resourceIds).stream()
                .filter(gym -> isSameUser(gym.getUser(), user))
                .map(gym -> {
                    Values values = Values.of(gym);
                    return PullResource.existing(GYM, gym.getId(), gym.getVersion(),
                            new GymState(values.name(), values.equipmentIds(), values.exerciseIds()));
                })
                .toList();
    }

    @Override
    public List<PullResource> readStates(User user, SyncResourceType resourceType, List<UUID> resourceIds) {
        if (resourceType == GYM) {
            return readStates(user, resourceIds);
        }
        return selectionRepository.findAllById(resourceIds).stream()
                .filter(selection -> isSameUser(selection.getUser(), user))
                .map(selection -> PullResource.existing(GYM_SELECTION, selection.getId(), selection.getVersion(),
                        new GymSelectionState(GymSelectionChange.Values.of(selection).gymId())))
                .toList();
    }

    private static void requireOwnedBy(User user, User owner, SyncResourceType type, UUID resourceId) {
        if (!isSameUser(owner, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + type + " " + resourceId);
        }
    }

    private static boolean isSameUser(User owner, User user) {
        return owner.getId().equals(user.getId());
    }
}
