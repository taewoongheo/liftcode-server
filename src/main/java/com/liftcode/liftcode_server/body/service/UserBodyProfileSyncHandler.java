package com.liftcode.liftcode_server.body.service;

import com.liftcode.liftcode_server.body.domain.UserBodyProfile;
import com.liftcode.liftcode_server.body.dto.UserBodyProfileState;
import com.liftcode.liftcode_server.body.repository.UserBodyProfileRepository;
import com.liftcode.liftcode_server.body.service.UserBodyProfileChange.Creation;
import com.liftcode.liftcode_server.body.service.UserBodyProfileChange.Deletion;
import com.liftcode.liftcode_server.body.service.UserBodyProfileChange.Update;
import com.liftcode.liftcode_server.body.service.UserBodyProfileChange.Values;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Year;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.USER_BODY_PROFILE;

/**
 * Handles {@code USER_BODY_PROFILE} for sync. A user has at most one profile, which {@link BodySyncRules} checks when
 * one is created. The fields are all set, or all null for a profile the user has not filled in, within the app's
 * ranges ({@code user-profile/body-profile.ts}), which the database checks too.
 */
@Component
@RequiredArgsConstructor
class UserBodyProfileSyncHandler implements SyncHandler {

    private final UserBodyProfileRepository profileRepository;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return USER_BODY_PROFILE;
    }

    @Override
    public UserBodyProfileChange parse(PushChange pushChange) {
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

    /** Applies the database checks before any write, so an invalid profile returns 400 instead of failing on them. */
    private Values readValues(PushChange pushChange) {
        Values values = valuesReader.readAll(pushChange.values(), Values.class);
        long setFields = Stream.of(values.sex(), values.birthYear(), values.heightCm(), values.weightKg())
                .filter(Objects::nonNull)
                .count();
        if (setFields == 0) {
            return values;
        }
        if (setFields != 4) {
            throw new InvalidRequestException(
                    "Fields 'sex', 'birthYear', 'heightCm' and 'weightKg' must be all set or all null");
        }
        // The database compares with its current date in the session's time zone, which the driver sets to the JVM's.
        int currentYear = Year.now().getValue();
        if (values.birthYear() < 1900 || values.birthYear() > currentYear) {
            throw new InvalidRequestException("Field 'birthYear' must be 1900 to " + currentYear);
        }
        if (!(values.heightCm() >= 80 && values.heightCm() <= 250)) {
            throw new InvalidRequestException("Field 'heightCm' must be 80 to 250");
        }
        if (!(values.weightKg() > 0 && values.weightKg() <= 300)) {
            throw new InvalidRequestException("Field 'weightKg' must be greater than 0 and at most 300");
        }
        return values;
    }

    /**
     * Returns a conflict for each created profile ID that the user already has, and for each updated or deleted
     * profile whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> profileIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, UserBodyProfile> existingProfiles = profileRepository.findAllById(profileIds).stream()
                .collect(Collectors.toMap(UserBodyProfile::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            UserBodyProfile existing = existingProfiles.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(USER_BODY_PROFILE, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Body profile not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(USER_BODY_PROFILE, existing.getId(), existing.getVersion()));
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

                UserBodyProfile profile = profileRepository.save(new UserBodyProfile(pushChange.resourceId(), user,
                        parsedValues.sex(), parsedValues.birthYear(), parsedValues.heightCm(), parsedValues.weightKg()));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        profile.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                Values parsedValues = update.parsedValues();

                UserBodyProfile profile = profileRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException("Body profile not found: " + pushChange.resourceId()));
                Values storedValues = Values.of(profile);
                profile.change(parsedValues.sex(), parsedValues.birthYear(), parsedValues.heightCm(),
                        parsedValues.weightKg());
                // The version is incremented at flush, and an unchanged profile leaves it as it was.
                profileRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        profile.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                profileRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not a body profile change: " + change.pushChange().resourceType());
        }
    }

    @Override
    public List<UUID> findIds(User user) {
        return profileRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return profileRepository.findAllById(resourceIds).stream()
                .filter(profile -> isOwnedBy(profile, user))
                .map(profile -> PullResource.existing(USER_BODY_PROFILE, profile.getId(), profile.getVersion(),
                        new UserBodyProfileState(profile.getSex(), profile.getBirthYear(), profile.getHeightCm(),
                                profile.getWeightKg())))
                .toList();
    }

    private static void requireOwnedBy(UserBodyProfile profile, User user) {
        if (!isOwnedBy(profile, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + USER_BODY_PROFILE + " " + profile.getId());
        }
    }

    private static boolean isOwnedBy(UserBodyProfile profile, User user) {
        return profile.getUser().getId().equals(user.getId());
    }
}
