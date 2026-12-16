package com.liftcode.liftcode_server.gym.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.gym.domain.Gym;
import com.liftcode.liftcode_server.gym.domain.GymEquipmentWeightSetting;
import com.liftcode.liftcode_server.gym.domain.WeightMethod;
import com.liftcode.liftcode_server.gym.dto.GymEquipmentWeightSettingState;
import com.liftcode.liftcode_server.gym.repository.GymEquipmentWeightSettingRepository;
import com.liftcode.liftcode_server.gym.repository.GymRepository;
import com.liftcode.liftcode_server.gym.service.GymEquipmentWeightSettingChange.Creation;
import com.liftcode.liftcode_server.gym.service.GymEquipmentWeightSettingChange.CreationValues;
import com.liftcode.liftcode_server.gym.service.GymEquipmentWeightSettingChange.Deletion;
import com.liftcode.liftcode_server.gym.service.GymEquipmentWeightSettingChange.Update;
import com.liftcode.liftcode_server.gym.service.GymEquipmentWeightSettingChange.UpdateValues;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.ResourceKey;
import com.liftcode.liftcode_server.sync.service.StoredParents;
import com.liftcode.liftcode_server.sync.service.SyncHandler;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.SyncValuesReader;
import com.liftcode.liftcode_server.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM_EQUIPMENT_WEIGHT_SETTING;

/**
 * Handles {@code GYM_EQUIPMENT_WEIGHT_SETTING} for sync: the weights one equipment offers in one gym, as ranges or
 * as a bar with plates. A gym has at most one setting for each equipment. The setting has a random ID, as other
 * resources do, and two devices that each set up one equipment offline get {@code CONFLICT} on the later push from
 * {@link GymSyncRules}. Resetting a setting to the app's default deletes it.
 * <p>
 * A setting belongs to a gym, which may be created in the same operation, so the handler checks the gym when it
 * applies the setting. {@link SyncService} applies gyms before their settings. Deleting the gym deletes its settings.
 */
@Component
@RequiredArgsConstructor
class GymEquipmentWeightSettingSyncHandler implements SyncHandler {

    private final GymEquipmentWeightSettingRepository settingRepository;
    private final GymRepository gymRepository;
    private final EquipmentCatalog equipmentCatalog;
    private final SyncValuesReader valuesReader;

    @Override
    public SyncResourceType resourceType() {
        return GYM_EQUIPMENT_WEIGHT_SETTING;
    }

    @Override
    public GymEquipmentWeightSettingChange parse(PushChange pushChange) {
        switch (pushChange.changeKind()) {
            case CREATE -> {
                if (pushChange.baseVersion() != null) {
                    throw new InvalidRequestException(
                            "A create must not have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                CreationValues parsedValues = valuesReader.readAll(pushChange.values(), CreationValues.class);
                String equipmentId = parsedValues.equipmentId();
                Set<WeightMethod> supported = equipmentCatalog.findWeightMethods(equipmentId)
                        .orElseThrow(() -> new InvalidRequestException("Equipment not in the catalog: " + equipmentId));
                UpdateValues settingValues = WeightSettingRules.checkValues(parsedValues.settingValues());
                WeightSettingRules.checkMethods(equipmentId, supported, settingValues);
                return new Creation(pushChange, new CreationValues(parsedValues.gymId(), equipmentId, settingValues));
            }
            case UPDATE -> {
                if (pushChange.baseVersion() == null) {
                    throw new InvalidRequestException(
                            "An update must have a base version: " + pushChange.resourceType() + " " + pushChange.resourceId());
                }
                // The equipment is stored, so findConflicts checks the methods it supports.
                UpdateValues parsedValues = valuesReader.readAll(pushChange.values(), UpdateValues.class);
                return new Update(pushChange, WeightSettingRules.checkValues(parsedValues));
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
     * Returns a conflict for each created setting ID that the user already has, and for each updated or deleted
     * setting whose base version is not its current version. Checks an update against the stored equipment.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> settingIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, GymEquipmentWeightSetting> existingSettings = settingRepository.findAllById(settingIds).stream()
                .collect(Collectors.toMap(GymEquipmentWeightSetting::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            GymEquipmentWeightSetting existing = existingSettings.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(GYM_EQUIPMENT_WEIGHT_SETTING, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Equipment weight setting not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (change instanceof Update update) {
                String equipmentId = existing.getEquipmentId();
                Set<WeightMethod> supported = equipmentCatalog.findWeightMethods(equipmentId).orElse(Set.of());
                WeightSettingRules.checkMethods(equipmentId, supported, update.parsedValues());
            }
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(GYM_EQUIPMENT_WEIGHT_SETTING, existing.getId(), existing.getVersion()));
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
                if (storedParents.isDeleted(GYM, parsedValues.gymId(), gymRepository)) {
                    return Optional.empty();
                }

                Gym gym = findOwnedGym(user, parsedValues.gymId());
                GymEquipmentWeightSetting setting = new GymEquipmentWeightSetting(
                        pushChange.resourceId(), gym, parsedValues.equipmentId(), parsedValues.activeWeightMethod());
                applyValues(setting, parsedValues.settingValues());
                settingRepository.save(setting);

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        setting.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                if (!settingRepository.existsById(pushChange.resourceId())) {
                    // findConflicts found it stored, so a parent deleted earlier in this operation took it.
                    return Optional.empty();
                }
                UpdateValues parsedValues = update.parsedValues();

                GymEquipmentWeightSetting setting = settingRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException(
                                "Equipment weight setting not found: " + pushChange.resourceId()));
                UpdateValues storedValues = UpdateValues.of(setting);
                applyValues(setting, parsedValues);
                // The version is incremented at flush, also for a change to the ranges or plates alone, and an
                // unchanged setting leaves it as it was.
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
                if (!settingRepository.existsById(pushChange.resourceId())) {
                    // findConflicts found it stored, so a parent deleted earlier in this operation took it.
                    return Optional.empty();
                }
                settingRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not an equipment weight setting change: " + change.pushChange().resourceType());
        }
    }

    private static void applyValues(GymEquipmentWeightSetting setting, UpdateValues values) {
        setting.changeWeightMethod(values.activeWeightMethod());
        setting.changeRangeUnit(values.rangeUnit());
        setting.changeBarUnit(values.barUnit());
        setting.changeBarWeight(values.barWeight());
        setting.replaceRanges(values.rangesByPosition());
        setting.replacePlateDenominations(values.plateDenominations());
    }

    /** Returns the user's gym, including one created earlier in the same operation. */
    private Gym findOwnedGym(User user, UUID gymId) {
        Gym gym = gymRepository.findById(gymId)
                .orElseThrow(() -> new InvalidRequestException("Gym not found: " + gymId));
        if (!gym.getUser().getId().equals(user.getId())) {
            throw new InvalidRequestException("Resource belongs to another user: " + GYM + " " + gymId);
        }
        return gym;
    }

    @Override
    public List<ResourceKey> parentsOf(ParsedChange change) {
        return change instanceof Creation creation
                ? List.of(new ResourceKey(GYM, creation.parsedValues().gymId()))
                : List.of();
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
                .map(setting -> PullResource.existing(
                        GYM_EQUIPMENT_WEIGHT_SETTING, setting.getId(), setting.getVersion(), toState(setting)))
                .toList();
    }

    private static GymEquipmentWeightSettingState toState(GymEquipmentWeightSetting setting) {
        UpdateValues values = UpdateValues.of(setting);
        return new GymEquipmentWeightSettingState(
                setting.getGym().getId(),
                setting.getEquipmentId(),
                values.activeWeightMethod(),
                values.rangeUnit(),
                values.barUnit(),
                values.barWeight(),
                values.ranges().stream()
                        .map(range -> new GymEquipmentWeightSettingState.Range(
                                range.position().intValue(), range.minWeight(), range.maxWeight(), range.increment()))
                        .toList(),
                values.plateDenominations());
    }

    private static void requireOwnedBy(GymEquipmentWeightSetting setting, User user) {
        if (!isOwnedBy(setting, user)) {
            throw new InvalidRequestException(
                    "Resource belongs to another user: " + GYM_EQUIPMENT_WEIGHT_SETTING + " " + setting.getId());
        }
    }

    private static boolean isOwnedBy(GymEquipmentWeightSetting setting, User user) {
        return setting.getGym().getUser().getId().equals(user.getId());
    }
}
