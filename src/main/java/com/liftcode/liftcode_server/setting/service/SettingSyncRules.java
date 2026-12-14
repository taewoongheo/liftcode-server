package com.liftcode.liftcode_server.setting.service;

import com.liftcode.liftcode_server.setting.domain.RestTimerCategory;
import com.liftcode.liftcode_server.setting.repository.RestTimerCategoryOverrideRepository;
import com.liftcode.liftcode_server.setting.repository.RestTimerExerciseOverrideRepository;
import com.liftcode.liftcode_server.setting.repository.StatisticsSettingRepository;
import com.liftcode.liftcode_server.setting.repository.WorkoutSettingRepository;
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

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.REST_TIMER_CATEGORY_OVERRIDE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.REST_TIMER_EXERCISE_OVERRIDE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.STATISTICS_SETTING;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SETTING;

/**
 * Checks, for {@link SyncService}, on the state an operation would leave, that a user has at most one workout setting,
 * one statistics setting, one rest timer override for each category and one for each exercise. Each has a random ID,
 * so two devices that each create one offline push two IDs, and the later create gets {@code CONFLICT} on the stored
 * one (see {@link UniqueKeyConflicts}).
 */
@Component
@RequiredArgsConstructor
class SettingSyncRules implements SyncRules {

    private final WorkoutSettingRepository workoutSettingRepository;
    private final StatisticsSettingRepository statisticsSettingRepository;
    private final RestTimerCategoryOverrideRepository categoryOverrideRepository;
    private final RestTimerExerciseOverrideRepository exerciseOverrideRepository;

    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        RuleConflicts ruleConflicts = new RuleConflicts(changes);
        // The key of a setting is the user: each user has one of each.
        UniqueKeyConflicts<UUID> workoutSettings = new UniqueKeyConflicts<>(WORKOUT_SETTING, changes, ruleConflicts);
        UniqueKeyConflicts<UUID> statisticsSettings = new UniqueKeyConflicts<>(STATISTICS_SETTING, changes, ruleConflicts);
        UniqueKeyConflicts<RestTimerCategory> categoryOverrides =
                new UniqueKeyConflicts<>(REST_TIMER_CATEGORY_OVERRIDE, changes, ruleConflicts);
        UniqueKeyConflicts<String> exerciseOverrides =
                new UniqueKeyConflicts<>(REST_TIMER_EXERCISE_OVERRIDE, changes, ruleConflicts);

        for (ParsedChange change : changes) {
            UUID resourceId = change.pushChange().resourceId();
            switch (change) {
                case WorkoutSettingChange.Creation ignored -> workoutSettings.addCreated(user.getId(), resourceId);
                case StatisticsSettingChange.Creation ignored -> statisticsSettings.addCreated(user.getId(), resourceId);
                case RestTimerCategoryOverrideChange.Creation creation ->
                        categoryOverrides.addCreated(creation.parsedValues().category(), resourceId);
                case RestTimerExerciseOverrideChange.Creation creation ->
                        exerciseOverrides.addCreated(creation.parsedValues().exerciseId(), resourceId);
                default -> {
                }
            }
        }

        if (workoutSettings.hasCreated()) {
            workoutSettingRepository.findByUser(user)
                    .ifPresent(stored -> workoutSettings.addStored(user.getId(), stored.getId(), stored.getVersion()));
        }
        if (statisticsSettings.hasCreated()) {
            statisticsSettingRepository.findByUser(user)
                    .ifPresent(stored -> statisticsSettings.addStored(user.getId(), stored.getId(), stored.getVersion()));
        }
        if (categoryOverrides.hasCreated()) {
            categoryOverrideRepository.findAllByUserAndCategoryIn(user, categoryOverrides.createdKeys())
                    .forEach(stored -> categoryOverrides.addStored(
                            stored.getCategory(), stored.getId(), stored.getVersion()));
        }
        if (exerciseOverrides.hasCreated()) {
            exerciseOverrideRepository.findAllByUserAndExerciseIdIn(user, exerciseOverrides.createdKeys())
                    .forEach(stored -> exerciseOverrides.addStored(
                            stored.getExerciseId(), stored.getId(), stored.getVersion()));
        }

        workoutSettings.addConflicts(key -> "User has more than one workout setting");
        statisticsSettings.addConflicts(key -> "User has more than one statistics setting");
        categoryOverrides.addConflicts(category -> "More than one rest timer override for category " + category);
        exerciseOverrides.addConflicts(exerciseId -> "More than one rest timer override for exercise " + exerciseId);
        return ruleConflicts.toList();
    }
}
