package com.liftcode.liftcode_server.gym.service;

import com.liftcode.liftcode_server.gym.domain.GymEquipmentWeightSetting;
import com.liftcode.liftcode_server.gym.repository.GymEquipmentWeightSettingRepository;
import com.liftcode.liftcode_server.gym.service.GymEquipmentWeightSettingChange.Creation;
import com.liftcode.liftcode_server.gym.service.GymEquipmentWeightSettingChange.Deletion;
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
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM_EQUIPMENT_WEIGHT_SETTING;

/**
 * Checks, for {@link SyncService}, that a gym has at most one weight setting for each equipment, on the state an
 * operation would leave.
 * <p>
 * A setting has a random ID, so two devices that each set up the same equipment offline push two IDs. A create for an
 * equipment that keeps a stored setting the operation does not delete is a conflict on that setting, and the device
 * keeps the setting that reached the server first. An operation that creates two settings for one equipment by itself
 * is rejected. The gym and the equipment of a setting never change, so only creates can break the rule.
 */
@Component
@RequiredArgsConstructor
class GymSyncRules implements SyncRules {

    private final GymEquipmentWeightSettingRepository settingRepository;

    private record SettingKey(UUID gymId, String equipmentId) {}

    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        Map<SettingKey, List<UUID>> settingsByKey = new LinkedHashMap<>();
        for (ParsedChange change : changes) {
            if (change instanceof Creation creation) {
                SettingKey key = new SettingKey(creation.parsedValues().gymId(), creation.parsedValues().equipmentId());
                settingsByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(creation.pushChange().resourceId());
            }
        }
        if (settingsByKey.isEmpty()) {
            return List.of();
        }

        Set<UUID> deletedIds = changes.stream()
                .filter(change -> change instanceof Deletion)
                .map(change -> change.pushChange().resourceId())
                .collect(Collectors.toSet());
        Set<UUID> gymIds = settingsByKey.keySet().stream().map(SettingKey::gymId).collect(Collectors.toSet());
        RuleConflicts ruleConflicts = new RuleConflicts(changes);
        // Only the user's gyms: a create for another user's gym is rejected when it is applied.
        for (GymEquipmentWeightSetting stored : settingRepository.findAllForGyms(user, gymIds)) {
            List<UUID> sameKey = settingsByKey.get(new SettingKey(stored.getGym().getId(), stored.getEquipmentId()));
            if (sameKey != null && !deletedIds.contains(stored.getId())) {
                ruleConflicts.addStored(GYM_EQUIPMENT_WEIGHT_SETTING, stored.getId(), stored.getVersion());
                sameKey.add(stored.getId());
            }
        }
        settingsByKey.forEach((key, settingIds) -> {
            if (settingIds.size() > 1) {
                ruleConflicts.add("Gym %s has more than one weight setting for %s".formatted(key.gymId(), key.equipmentId()),
                        GYM_EQUIPMENT_WEIGHT_SETTING, settingIds);
            }
        });
        return ruleConflicts.toList();
    }
}
