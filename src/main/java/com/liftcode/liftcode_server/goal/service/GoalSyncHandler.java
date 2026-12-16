package com.liftcode.liftcode_server.goal.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.goal.domain.Goal;
import com.liftcode.liftcode_server.goal.dto.GoalState;
import com.liftcode.liftcode_server.goal.repository.GoalRepository;
import com.liftcode.liftcode_server.goal.service.GoalChange.Creation;
import com.liftcode.liftcode_server.goal.service.GoalChange.Deletion;
import com.liftcode.liftcode_server.goal.service.GoalChange.Update;
import com.liftcode.liftcode_server.goal.service.GoalChange.Values;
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
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GOAL;

/**
 * Handles {@code GOAL} for sync. A user has any number of goals. The app keeps at most one goal open, without an
 * {@code endedAt}, and closes the older ones itself when two devices each started one offline
 * ({@code goal/repository.ts}), so the server does not check it.
 * <p>
 * The server stores a goal as the app wrote it and reads nothing in it. It checks only what the database checks: the
 * goal is a JSON object with a list of 1 to 20 conditions.
 */
@Component
@RequiredArgsConstructor
class GoalSyncHandler implements SyncHandler {

    private static final int MAX_CONDITIONS = 20;
    private static final TypeReference<Map<String, Object>> GOAL_TYPE = new TypeReference<>() {};
    /** Compares two JSON numbers by value, whatever their form, and any other two values as they are. */
    private static final Comparator<JsonNode> NUMBERS_BY_VALUE = (a, b) -> a.isNumber() && b.isNumber()
            ? a.decimalValue().compareTo(b.decimalValue())
            : a.equals(b) ? 0 : 1;

    private final GoalRepository goalRepository;
    private final SyncValuesReader valuesReader;
    private final JsonMapper jsonMapper;

    @Override
    public SyncResourceType resourceType() {
        return GOAL;
    }

    @Override
    public GoalChange parse(PushChange pushChange) {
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
        if (!(values.goal().get("conditions") instanceof List<?> conditions)
                || conditions.isEmpty() || conditions.size() > MAX_CONDITIONS) {
            throw new InvalidRequestException(
                    "Field 'goal' must have a 'conditions' list of 1 to %d conditions".formatted(MAX_CONDITIONS));
        }
        return values;
    }

    /**
     * Returns a conflict for each created goal ID that the user already has, and for each updated or deleted
     * goal whose base version is not its current version.
     */
    @Override
    public List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes) {
        List<UUID> goalIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .toList();
        Map<UUID, Goal> existingGoals = goalRepository.findAllById(goalIds).stream()
                .collect(Collectors.toMap(Goal::getId, Function.identity()));

        List<ResourceVersion> conflicts = new ArrayList<>();
        for (ParsedChange change : changes) {
            PushChange pushChange = change.pushChange();
            Goal existing = existingGoals.get(pushChange.resourceId());

            if (pushChange.changeKind() == CREATE) {
                if (existing != null) {
                    requireOwnedBy(existing, user);
                    conflicts.add(new ResourceVersion(GOAL, existing.getId(), existing.getVersion()));
                }
                continue;
            }

            if (existing == null) {
                throw new InvalidRequestException("Goal not found: " + pushChange.resourceId());
            }
            requireOwnedBy(existing, user);
            if (!existing.getVersion().equals(pushChange.baseVersion())) {
                conflicts.add(new ResourceVersion(GOAL, existing.getId(), existing.getVersion()));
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

                Goal goal = goalRepository.save(new Goal(pushChange.resourceId(), user,
                        jsonMapper.writeValueAsString(parsedValues.goal())));

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        goal.getVersion(),
                        valuesReader.toValues(parsedValues)));
            }
            case Update update -> {
                PushChange pushChange = update.pushChange();
                Values parsedValues = update.parsedValues();

                Goal goal = goalRepository.findById(pushChange.resourceId())
                        .orElseThrow(() -> new InvalidRequestException("Goal not found: " + pushChange.resourceId()));
                Values storedValues = new Values(goalOf(goal));
                // An unchanged goal is left alone to keep the version.
                boolean changed = !isSameGoal(goal, parsedValues.goal());
                if (changed) {
                    goal.changeGoalJson(jsonMapper.writeValueAsString(parsedValues.goal()));
                }
                // The version is incremented at flush.
                goalRepository.flush();

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        goal.getVersion(),
                        changed ? valuesReader.toChangedValues(storedValues, parsedValues) : Map.of()));
            }
            case Deletion deletion -> {
                PushChange pushChange = deletion.pushChange();
                goalRepository.deleteById(pushChange.resourceId());

                return Optional.of(new SyncChange(
                        pushChange.resourceType(),
                        pushChange.resourceId(),
                        pushChange.changeKind(),
                        pushChange.baseVersion() + 1,
                        null));
            }
            default -> throw new IllegalArgumentException(
                    "Not a goal change: " + change.pushChange().resourceType());
        }
    }

    @Override
    public List<UUID> findIds(User user) {
        return goalRepository.findIds(user);
    }

    @Override
    public List<PullResource> readStates(User user, List<UUID> resourceIds) {
        // The IDs come from this user's change log, but another user may have created a deleted ID again.
        return goalRepository.findAllById(resourceIds).stream()
                .filter(goal -> isOwnedBy(goal, user))
                .map(goal -> PullResource.existing(GOAL, goal.getId(), goal.getVersion(),
                        new GoalState(goalOf(goal))))
                .toList();
    }

    private Map<String, Object> goalOf(Goal goal) {
        return jsonMapper.readValue(goal.getGoalJson(), GOAL_TYPE);
    }

    /**
     * Whether the stored goal and the pushed one are the same JSON value. The database returns the JSON in its own
     * format, so the strings cannot be compared. Numbers compare by value: the server writes the double 10,000,000 as
     * {@code 1.0E7}, which the database returns as {@code 10000000} and Jackson then reads as an integer.
     */
    private boolean isSameGoal(Goal goal, Map<String, Object> pushedGoal) {
        return jsonMapper.readTree(goal.getGoalJson()).equals(NUMBERS_BY_VALUE, jsonMapper.valueToTree(pushedGoal));
    }

    private static void requireOwnedBy(Goal goal, User user) {
        if (!isOwnedBy(goal, user)) {
            throw new InvalidRequestException("Resource belongs to another user: " + GOAL + " " + goal.getId());
        }
    }

    private static boolean isOwnedBy(Goal goal, User user) {
        return goal.getUser().getId().equals(user.getId());
    }
}
