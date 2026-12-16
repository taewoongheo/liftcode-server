package com.liftcode.liftcode_server.setting.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.setting.domain.WorkoutSetting;
import com.liftcode.liftcode_server.setting.dto.WorkoutSettingState;
import com.liftcode.liftcode_server.setting.repository.WorkoutSettingRepository;
import com.liftcode.liftcode_server.setting.service.WorkoutSettingChange.Creation;
import com.liftcode.liftcode_server.setting.service.WorkoutSettingChange.Deletion;
import com.liftcode.liftcode_server.setting.service.WorkoutSettingChange.Update;
import com.liftcode.liftcode_server.setting.service.WorkoutSettingChange.Values;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SETTING;

/**
 * Handles {@code WORKOUT_SETTING} for sync. A user has at most one workout setting, which {@link SettingSyncRules}
 * checks when one is created.
 */
@Component
@RequiredArgsConstructor
class WorkoutSettingSyncHandler implements SyncHandler {

    private final WorkoutSettingRepository settingRepository;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return WORKOUT_SETTING;
    }

    @Override
    public WorkoutSettingChange parse(PushChange pushChange) {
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
        return valuesReader.readAll(pushChange.values(), Values.class);
    }

    /**
     * Returns a conflict for each created setting ID that the user already has, and for each updated or deleted
     * setting whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> settingIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, WorkoutSetting> existingSettings = settingRepository.findAllById(settingIds).stream()
                .collect(Collectors.toMap(WorkoutSetting::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            WorkoutSetting existing = existingSettings.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(WORKOUT_SETTING, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Workout setting not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(WORKOUT_SETTING, existing.getId(), existing.getVersion()));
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

                WorkoutSetting setting = settingRepository.save(new WorkoutSetting(pushChange.resourceId(), user,
                        parsedValues.rirTrackingEnabled(), parsedValues.restTimerEnabled()));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        setting.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                Values parsedValues = update.parsedValues();

                WorkoutSetting setting = settingRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException("Workout setting not found: " + pushChange.resourceId()));
                Values storedValues = Values.of(setting);
                setting.change(parsedValues.rirTrackingEnabled(), parsedValues.restTimerEnabled());
                // The version is incremented at flush, and an unchanged setting leaves it as it was.
                settingRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        setting.getVersion(),
                        valuesReader.toChangedValues(storedValues, parsedValues)));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                settingRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not a workout setting change: " + change.pushChange().resourceType());
        }
    }

    @Override
    public List<UUID> findIds(User user) {
        return settingRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return settingRepository.findAllById(resourceIds).stream()
                .filter(setting -> isOwnedBy(setting, user))
                .map(setting -> PullResource.existing(WORKOUT_SETTING, setting.getId(), setting.getVersion(),
                        new WorkoutSettingState(setting.isRirTrackingEnabled(), setting.isRestTimerEnabled())))
                .toList();
    }

    private static void requireOwnedBy(WorkoutSetting setting, User user) {
        if (!isOwnedBy(setting, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + WORKOUT_SETTING + " " + setting.getId());
        }
    }

    private static boolean isOwnedBy(WorkoutSetting setting, User user) {
        return setting.getUser().getId().equals(user.getId());
    }
}
