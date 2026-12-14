package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;

import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Collects, for a {@link SyncRules}, the conflicts of an operation that would break a rule spanning several
 * resources, such as a superset link between two exercises or a set that does not fit its exercise.
 * <p>
 * Every base version in the operation matched, and a client keeps the rules on the state it saw. So a broken rule
 * that involves a stored resource the operation does not change comes from another device's change to that resource,
 * and the conflict lists it. When a broken rule involves only resources the operation changes, the operation
 * contradicts itself, and the push is rejected with 400.
 */
public final class RuleConflicts {

    private final Set<ResourceKey> changedResources;
    private final Map<ResourceKey, Integer> storedVersions = new HashMap<>();
    private final Set<ResourceVersion> conflicts = new LinkedHashSet<>();

    public RuleConflicts(List<ParsedChange> changes) {
        this.changedResources = changes.stream()
                .map(change -> new ResourceKey(change.pushChange().resourceType(), change.pushChange().resourceId()))
                .collect(Collectors.toSet());
    }

    /** Records the version of a stored resource that a broken rule can involve. */
    public void addStored(SyncResourceType resourceType, UUID resourceId, int version) {
        storedVersions.put(new ResourceKey(resourceType, resourceId), version);
    }

    /** Adds the resources of one type involved in a broken rule that the operation does not change. */
    public void add(String message, SyncResourceType resourceType, Collection<UUID> resourceIds) {
        add(message, resourceIds.stream().map(id -> new ResourceKey(resourceType, id)).toList());
    }

    /** Adds the resources involved in a broken rule that the operation does not change. */
    public void add(String message, Collection<ResourceKey> resources) {
        List<ResourceKey> others = resources.stream()
                .filter(resource -> !changedResources.contains(resource))
                .toList();
        if (others.isEmpty()) {
            throw new InvalidRequestException(message);
        }
        others.forEach(resource -> conflicts.add(new ResourceVersion(
                resource.resourceType(), resource.resourceId(), storedVersions.get(resource))));
    }

    public List<ResourceVersion> toList() {
        return List.copyOf(conflicts);
    }
}
