package com.liftcode.liftcode_server.setting.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.service.ExerciseCatalog;
import com.liftcode.liftcode_server.setting.domain.StatisticsSetting;
import com.liftcode.liftcode_server.setting.dto.StatisticsSettingState;
import com.liftcode.liftcode_server.setting.repository.StatisticsSettingRepository;
import com.liftcode.liftcode_server.setting.service.StatisticsSettingChange.Creation;
import com.liftcode.liftcode_server.setting.service.StatisticsSettingChange.Deletion;
import com.liftcode.liftcode_server.setting.service.StatisticsSettingChange.Update;
import com.liftcode.liftcode_server.setting.service.StatisticsSettingChange.Values;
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
import jakarta.annotation.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.STATISTICS_SETTING;

/**
 * Handles {@code STATISTICS_SETTING} for sync. A user has at most one statistics setting, which
 * {@link SettingSyncRules} checks when one is created.
 * <p>
 * Each favorite is an exercise or a muscle, written as {@code exercise:<key>} or {@code muscle:<key>} as the app
 * writes it ({@code statistics-favorites.ts}), at most once. An exercise must be in the server's catalog. The server has
 * no muscle catalog, so it checks only the form of a muscle key.
 */
@Component
class StatisticsSettingSyncHandler implements SyncHandler {

    private static final Pattern FAVORITE = Pattern.compile("(exercise|muscle):([a-z0-9_]+)");
    private static final TypeReference<List<String>> FAVORITES_TYPE = new TypeReference<>() {};

    private final StatisticsSettingRepository settingRepository;
    private final ExerciseCatalog exerciseCatalog;
    private final SyncValuesReader valuesReader;
    private final JsonMapper jsonMapper;

    StatisticsSettingSyncHandler(StatisticsSettingRepository settingRepository, ExerciseCatalog exerciseCatalog,
                                 SyncValuesReader valuesReader, JsonMapper jsonMapper) {
        this.settingRepository = settingRepository;
        this.exerciseCatalog = exerciseCatalog;
        this.valuesReader = valuesReader;
        this.jsonMapper = jsonMapper;
    }

    @Override
    public SyncResourceType resourceType() {
        return STATISTICS_SETTING;
    }

    @Override
    public StatisticsSettingChange parse(PushChange pushChange) {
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
        Values values = valuesReader.readAll(pushChange.values(), Values.class);
        if (values.favorites() == null) {
            return values;
        }
        Set<String> seen = new HashSet<>();
        for (String favorite : values.favorites()) {
            Matcher matcher = favorite == null ? null : FAVORITE.matcher(favorite);
            if (matcher == null || !matcher.matches()) {
                throw new InvalidRequestException(
                        "Field 'favorites' must hold 'exercise:<key>' or 'muscle:<key>': " + favorite);
            }
            if (!seen.add(favorite)) {
                throw new InvalidRequestException("Duplicate value in field 'favorites': " + favorite);
            }
            if (matcher.group(1).equals("exercise") && exerciseCatalog.findTrackingType(matcher.group(2)).isEmpty()) {
                throw new InvalidRequestException("Exercise not in the catalog: " + matcher.group(2));
            }
        }
        return values;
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
        Map<UUID, StatisticsSetting> existingSettings = settingRepository.findAllById(settingIds).stream()
                .collect(Collectors.toMap(StatisticsSetting::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            StatisticsSetting existing = existingSettings.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(STATISTICS_SETTING, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Statistics setting not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(STATISTICS_SETTING, existing.getId(), existing.getVersion()));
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

                StatisticsSetting setting = settingRepository.save(new StatisticsSetting(pushChange.resourceId(), user,
                        toJson(parsedValues.favorites())));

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

                StatisticsSetting setting = settingRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException("Statistics setting not found: " + pushChange.resourceId()));
                Values storedValues = new Values(favoritesOf(setting));
                // The database returns the JSON in its own format, which differs from the server's as a string, so an
                // unchanged list is left alone to keep the version.
                if (!storedValues.equals(parsedValues)) {
                    setting.changeFavoritesJson(toJson(parsedValues.favorites()));
                }
                // The version is incremented at flush.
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
                    "Not a statistics setting change: " + change.pushChange().resourceType());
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
                .map(setting -> PullResource.existing(STATISTICS_SETTING, setting.getId(), setting.getVersion(),
                        new StatisticsSettingState(favoritesOf(setting))))
                .toList();
    }

    private @Nullable String toJson(@Nullable List<String> favorites) {
        return favorites == null ? null : jsonMapper.writeValueAsString(favorites);
    }

    private @Nullable List<String> favoritesOf(StatisticsSetting setting) {
        String json = setting.getFavoritesJson();
        return json == null ? null : jsonMapper.readValue(json, FAVORITES_TYPE);
    }

    private static void requireOwnedBy(StatisticsSetting setting, User user) {
        if (!isOwnedBy(setting, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + STATISTICS_SETTING + " " + setting.getId());
        }
    }

    private static boolean isOwnedBy(StatisticsSetting setting, User user) {
        return setting.getUser().getId().equals(user.getId());
    }
}
