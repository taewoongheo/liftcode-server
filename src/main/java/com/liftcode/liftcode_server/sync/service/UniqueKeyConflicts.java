package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;

/**
 * Checks, for a {@link SyncRules}, that each key of one resource type names at most one of a user's rows, on the state
 * an operation would leave. The key is what the user has one row for, such as an exercise for a rest timer override,
 * or the user alone for a setting the user has one of.
 * <p>
 * Every row has a random ID, so two devices that each create a row for one key offline push two IDs. A create for a
 * key that a stored row has is a conflict on the stored row, unless the same operation deletes it, and the device keeps
 * the row that reached the server first. An operation that creates two rows for one key by itself is rejected. The key
 * of a row never changes, so only creates can break the rule.
 *
 * @param <K> the key type
 */
public final class UniqueKeyConflicts<K> {

    private final SyncResourceType resourceType;
    private final RuleConflicts ruleConflicts;
    private final Set<UUID> deletedIds;
    private final Map<K, List<UUID>> idsByKey = new LinkedHashMap<>();

    public UniqueKeyConflicts(SyncResourceType resourceType, List<ParsedChange> changes, RuleConflicts ruleConflicts) {
        this.resourceType = resourceType;
        this.ruleConflicts = ruleConflicts;
        this.deletedIds = changes.stream()
                .map(ParsedChange::pushChange)
                .filter(change -> change.resourceType() == resourceType && change.changeKind() == DELETE)
                .map(PushChange::resourceId)
                .collect(Collectors.toSet());
    }

    /** Records a row that the operation creates with the key. */
    public void addCreated(K key, UUID resourceId) {
        idsByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(resourceId);
    }

    /** Whether the operation creates any row of the type, so that the stored rows need to be read. */
    public boolean hasCreated() {
        return !idsByKey.isEmpty();
    }

    /** The keys of the created rows. The stored rows to pass to {@link #addStored} are the user's rows with them. */
    public Set<K> createdKeys() {
        return Set.copyOf(idsByKey.keySet());
    }

    /** Records a stored row of the user. A row with a key no create has, or one the operation deletes, is ignored. */
    public void addStored(K key, UUID resourceId, int version) {
        List<UUID> ids = idsByKey.get(key);
        if (ids == null || deletedIds.contains(resourceId)) {
            return;
        }
        ruleConflicts.addStored(resourceType, resourceId, version);
        ids.add(resourceId);
    }

    /**
     * Adds the stored rows of each key that would have more than one row to the conflicts, or rejects the operation when
     * it creates them all itself.
     */
    public void addConflicts(Function<K, String> message) {
        idsByKey.forEach((key, ids) -> {
            if (ids.size() > 1) {
                ruleConflicts.add(message.apply(key), resourceType, ids);
            }
        });
    }
}
