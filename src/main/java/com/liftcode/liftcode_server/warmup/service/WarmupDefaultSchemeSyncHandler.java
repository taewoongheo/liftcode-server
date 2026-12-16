package com.liftcode.liftcode_server.warmup.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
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
import com.liftcode.liftcode_server.warmup.domain.WarmupDefaultScheme;
import com.liftcode.liftcode_server.warmup.dto.WarmupDefaultSchemeState;
import com.liftcode.liftcode_server.warmup.dto.WarmupStepState;
import com.liftcode.liftcode_server.warmup.repository.WarmupDefaultSchemeRepository;
import com.liftcode.liftcode_server.warmup.service.WarmupDefaultSchemeChange.Creation;
import com.liftcode.liftcode_server.warmup.service.WarmupDefaultSchemeChange.Deletion;
import com.liftcode.liftcode_server.warmup.service.WarmupDefaultSchemeChange.Update;
import com.liftcode.liftcode_server.warmup.service.WarmupDefaultSchemeChange.Values;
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
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WARMUP_DEFAULT_SCHEME;

/**
 * Handles {@code WARMUP_DEFAULT_SCHEME} for sync. The default is the user's warmup steps for every exercise without its
 * own scheme. A user has at most one default, which {@link WarmupSchemeSyncRules} checks when one is created.
 * Resetting the default to the app's built-in steps deletes it. The steps are checked as
 * {@link WarmupStepValues#requireValid} describes.
 */
@Component
@RequiredArgsConstructor
class WarmupDefaultSchemeSyncHandler implements SyncHandler {

    private final WarmupDefaultSchemeRepository schemeRepository;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return WARMUP_DEFAULT_SCHEME;
    }

    @Override
    public WarmupDefaultSchemeChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                Values parsedValues = valuesReader.readAll(pushChange.values(), Values.class);
                WarmupStepValues.requireValid(parsedValues.steps());
                return new Creation(pushChange, parsedValues);
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                Values parsedValues = valuesReader.readAll(pushChange.values(), Values.class);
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
     * Returns a conflict for each created default ID that the user already has, and for each updated or deleted
     * default whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> schemeIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, WarmupDefaultScheme> existingSchemes = schemeRepository.findAllById(schemeIds).stream()
                .collect(Collectors.toMap(WarmupDefaultScheme::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            WarmupDefaultScheme existing = existingSchemes.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(WARMUP_DEFAULT_SCHEME, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Default warmup scheme not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(WARMUP_DEFAULT_SCHEME, existing.getId(), existing.getVersion()));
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

                WarmupDefaultScheme scheme = schemeRepository.save(new WarmupDefaultScheme(
                        pushChange.resourceId(), user, WarmupStepValues.toWarmupSteps(parsedValues.steps())));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        scheme.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                Values parsedValues = update.parsedValues();

                WarmupDefaultScheme scheme = schemeRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Default warmup scheme not found: " + pushChange.resourceId()));
                Values storedValues = Values.of(scheme);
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
                    "Not a default warmup scheme change: " + change.pushChange().resourceType());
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
                .map(scheme -> PullResource.existing(WARMUP_DEFAULT_SCHEME, scheme.getId(),
                        scheme.getVersion(),
                        new WarmupDefaultSchemeState(WarmupStepState.of(scheme.getSteps()))))
                .toList();
    }

    private static void requireOwnedBy(WarmupDefaultScheme scheme, User user) {
        if (!isOwnedBy(scheme, user)) {
            throw new InvalidRequestException(
                    "Resource belongs to another user: " + WARMUP_DEFAULT_SCHEME + " " + scheme.getId());
        }
    }

    private static boolean isOwnedBy(WarmupDefaultScheme scheme, User user) {
        return scheme.getUser().getId().equals(user.getId());
    }
}
