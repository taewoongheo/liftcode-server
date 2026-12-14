package com.liftcode.liftcode_server.body.service;

import com.liftcode.liftcode_server.body.repository.MeasurementSettingRepository;
import com.liftcode.liftcode_server.body.repository.UserBodyProfileRepository;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.RuleConflicts;
import com.liftcode.liftcode_server.sync.service.SyncRules;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.UniqueKeyConflicts;
import com.liftcode.liftcode_server.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.MEASUREMENT_SETTING;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.USER_BODY_PROFILE;

/**
 * Checks, for {@link SyncService}, that a user has at most one body profile and one measurement setting, on the state
 * an operation would leave. Each has a random ID, so two devices that each create one offline push two IDs, and the
 * later create gets {@code CONFLICT} on the stored one (see {@link UniqueKeyConflicts}).
 */
@Component
@RequiredArgsConstructor
class BodySyncRules implements SyncRules {

    private final UserBodyProfileRepository profileRepository;
    private final MeasurementSettingRepository measurementSettingRepository;

    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        RuleConflicts ruleConflicts = new RuleConflicts(changes);
        // The key is the user: each user has one of each.
        UniqueKeyConflicts<UUID> profiles = new UniqueKeyConflicts<>(USER_BODY_PROFILE, changes, ruleConflicts);
        UniqueKeyConflicts<UUID> settings = new UniqueKeyConflicts<>(MEASUREMENT_SETTING, changes, ruleConflicts);
        for (ParsedChange change : changes) {
            if (change instanceof UserBodyProfileChange.Creation creation) {
                profiles.addCreated(user.getId(), creation.pushChange().resourceId());
            } else if (change instanceof MeasurementSettingChange.Creation creation) {
                settings.addCreated(user.getId(), creation.pushChange().resourceId());
            }
        }

        if (profiles.hasCreated()) {
            profileRepository.findByUser(user)
                    .ifPresent(stored -> profiles.addStored(user.getId(), stored.getId(), stored.getVersion()));
        }
        if (settings.hasCreated()) {
            measurementSettingRepository.findByUser(user)
                    .ifPresent(stored -> settings.addStored(user.getId(), stored.getId(), stored.getVersion()));
        }
        profiles.addConflicts(key -> "User has more than one body profile");
        settings.addConflicts(key -> "User has more than one measurement setting");
        return ruleConflicts.toList();
    }
}
