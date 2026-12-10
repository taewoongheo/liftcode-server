package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Collects, for a handler's {@link SyncHandler#findConflicts}, the conflicts of an operation that would break a
 * rule spanning several resources of one type, such as each exercise once in a workout.
 * <p>
 * Every base version in the operation matched, so the stored resources it does not change are what another device
 * changed, and the conflict lists them. When a broken rule involves only resources the operation changes, the
 * operation contradicts itself, and the push is rejected with 400.
 */
public final class RuleConflicts {

    private final SyncResourceType resourceType;
    private final Set<UUID> changedIds;
    private final Map<UUID, Integer> storedVersions;
    private final Set<ResourceVersion> conflicts = new LinkedHashSet<>();

    /**
     * @param storedVersions the stored version of each resource that a broken rule can involve
     */
    public RuleConflicts(SyncResourceType resourceType, List<ParsedChange> changes,
                         Map<UUID, Integer> storedVersions) {
        this.resourceType = resourceType;
        this.changedIds = changes.stream()
                .map(change -> change.pushChange().resourceId())
                .collect(Collectors.toSet());
        this.storedVersions = storedVersions;
    }

    /** Adds the resources involved in a broken rule that the operation does not change. */
    public void add(String message, Collection<UUID> resourceIds) {
        List<UUID> others = resourceIds.stream()
                .filter(id -> !changedIds.contains(id))
                .toList();
        if (others.isEmpty()) {
            throw new InvalidRequestException(message);
        }
        others.forEach(id -> conflicts.add(new ResourceVersion(resourceType, id, storedVersions.get(id))));
    }

    public boolean isEmpty() {
        return conflicts.isEmpty();
    }

    public List<ResourceVersion> toList() {
        return List.copyOf(conflicts);
    }
}
