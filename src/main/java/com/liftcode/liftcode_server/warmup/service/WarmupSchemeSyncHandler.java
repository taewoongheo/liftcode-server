package com.liftcode.liftcode_server.warmup.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.service.ExerciseCatalog;
import com.liftcode.liftcode_server.warmup.service.WarmupSchemeChange.Creation;
import com.liftcode.liftcode_server.warmup.service.WarmupSchemeChange.CreationValues;
import com.liftcode.liftcode_server.warmup.service.WarmupSchemeChange.Deletion;
import com.liftcode.liftcode_server.warmup.service.WarmupSchemeChange.Update;
import com.liftcode.liftcode_server.warmup.service.WarmupSchemeChange.UpdateValues;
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
import com.liftcode.liftcode_server.warmup.domain.WarmupScheme;
import com.liftcode.liftcode_server.warmup.dto.WarmupSchemeState;
import com.liftcode.liftcode_server.warmup.dto.WarmupStepState;
import com.liftcode.liftcode_server.warmup.repository.WarmupSchemeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WARMUP_SCHEME;

/**
 * Handles {@code WARMUP_SCHEME} for sync. A scheme is the user's warmup steps for one catalog exercise. A user has at
 * most one scheme for each exercise, which {@link WarmupSchemeSyncRules} checks when one is created. The exercise key
 * never changes, so an update sends only the steps. Resetting a scheme to the default deletes it. The steps are checked
 * as {@link WarmupStepValues#requireValid} describes.
 */
@Component
@RequiredArgsConstructor
class WarmupSchemeSyncHandler implements SyncHandler {

    private final WarmupSchemeRepository schemeRepository;
    private final ExerciseCatalog exerciseCatalog;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return WARMUP_SCHEME;
    }

    @Override
    public WarmupSchemeChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
                String exerciseKey = parsedValues.exerciseKey();
                if (exerciseCatalog.findTrackingType(exerciseKey).isEmpty()) {
                    throw new InvalidRequestException("Exercise not in the catalog: " + exerciseKey);
                }
                WarmupStepValues.requireValid(parsedValues.steps());
                return new Creation(pushChange, parsedValues);
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                UpdateValues parsedValues = valuesReader.readAll(pushChange.values(), UpdateValues.class);
                WarmupStepValues.requireValid(parsedValues.steps());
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

    /**
     * Returns a conflict for each created scheme ID that the user already has, and for each updated or deleted
     * scheme whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> schemeIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, WarmupScheme> existingSchemes = schemeRepository.findAllById(schemeIds).stream()
                .collect(Collectors.toMap(WarmupScheme::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            WarmupScheme existing = existingSchemes.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(WARMUP_SCHEME, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Warmup scheme not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(WARMUP_SCHEME, existing.getId(), existing.getVersion()));
            }
        }
        return conflicts;
    }

    @Override
    public Optional<SyncChange> apply(User user, ParsedChange change, StoredParents storedParents) {
        switch (change) {
            case Creation creation -> {
                PushChange pushChange = creation.pushChange();
                CreationValues parsedValues = creation.parsedValues();

                WarmupScheme scheme = schemeRepository.save(new WarmupScheme(pushChange.resourceId(), user,
                        parsedValues.exerciseKey(), WarmupStepValues.toWarmupSteps(parsedValues.steps())));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        scheme.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                UpdateValues parsedValues = update.parsedValues();

                WarmupScheme scheme = schemeRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Warmup scheme not found: " + pushChange.resourceId()));
                UpdateValues storedValues = UpdateValues.of(scheme);
                scheme.replaceSteps(WarmupStepValues.toWarmupSteps(parsedValues.steps()));
                // The version is incremented at flush, also for a change to the steps alone, and unchanged steps leave it
                // as it was.
                schemeRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        scheme.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                schemeRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not a warmup scheme change: " + change.pushChange().resourceType());
        }
    }

    @Override
    public List<UUID> findIds(User user) {
        return schemeRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return schemeRepository.findAllById(resourceIds).stream()
                .filter(scheme -> isOwnedBy(scheme, user))
                .map(scheme -> PullResource.existing(WARMUP_SCHEME, scheme.getId(),
                        scheme.getVersion(),
                        new WarmupSchemeState(scheme.getExerciseKey(), WarmupStepState.of(scheme.getSteps()))))
                .toList();
    }

    private static void requireOwnedBy(WarmupScheme scheme, User user) {
        if (!isOwnedBy(scheme, user)) {
            throw new InvalidRequestException(
                    "Resource belongs to another user: " + WARMUP_SCHEME + " " + scheme.getId());
        }
    }

    private static boolean isOwnedBy(WarmupScheme scheme, User user) {
        return scheme.getUser().getId().equals(user.getId());
    }
}
