package com.liftcode.liftcode_server.warmup.service;

import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import com.liftcode.liftcode_server.sync.service.RuleConflicts;
import com.liftcode.liftcode_server.sync.service.SyncRules;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.sync.service.UniqueKeyConflicts;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.warmup.repository.WarmupDefaultSchemeRepository;
import com.liftcode.liftcode_server.warmup.repository.WarmupSchemeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WARMUP_DEFAULT_SCHEME;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WARMUP_SCHEME;

/**
 * Checks, for {@link SyncService}, that a user has at most one warmup scheme for each exercise and one default, on the
 * state an operation would leave. Each has a random ID, so two devices that each customize one exercise, or the
 * default, offline push two IDs, and the later create gets {@code CONFLICT} on the stored one (see
 * {@link UniqueKeyConflicts}).
 */
@Component
@RequiredArgsConstructor
class WarmupSchemeSyncRules implements SyncRules {

    private final WarmupSchemeRepository schemeRepository;
    private final WarmupDefaultSchemeRepository defaultSchemeRepository;

    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        RuleConflicts ruleConflicts = new RuleConflicts(changes);
        UniqueKeyConflicts<String> schemes = new UniqueKeyConflicts<>(WARMUP_SCHEME, changes, ruleConflicts);
        // The key of a default is the user: each user has one.
        UniqueKeyConflicts<UUID> defaults = new UniqueKeyConflicts<>(WARMUP_DEFAULT_SCHEME, changes, ruleConflicts);
        for (ParsedChange change : changes) {
            if (change instanceof WarmupSchemeChange.Creation creation) {
                schemes.addCreated(creation.parsedValues().exerciseKey(), creation.pushChange().resourceId());
            } else if (change instanceof WarmupDefaultSchemeChange.Creation creation) {
                defaults.addCreated(user.getId(), creation.pushChange().resourceId());
            }
        }

        if (schemes.hasCreated()) {
            schemeRepository.findAllByUserAndExerciseKeyIn(user, schemes.createdKeys())
                    .forEach(stored -> schemes.addStored(stored.getExerciseKey(), stored.getId(), stored.getVersion()));
        }
        if (defaults.hasCreated()) {
            defaultSchemeRepository.findByUser(user)
                    .ifPresent(stored -> defaults.addStored(user.getId(), stored.getId(), stored.getVersion()));
        }
        schemes.addConflicts(exerciseKey -> "More than one warmup scheme for exercise " + exerciseKey);
        defaults.addConflicts(key -> "User has more than one default warmup scheme");
        return ruleConflicts.toList();
    }
}
