package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.user.domain.User;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Handles one resource type for sync, or several that belong together, such as a gym and the selection of one:
 * parses and applies its pushed changes, and reads its current states for pull. {@link SyncService} calls every
 * method inside its transaction, and passes only the changes this handler parsed.
 */
public interface SyncHandler {

    /** The resource type this handler handles, or the main one of several. */
    SyncResourceType resourceType();

    /** Every resource type this handler handles. Only {@link #resourceType} by default. */
    default Set<SyncResourceType> resourceTypes() {
        return Set.of(resourceType());
    }

    /** Validates one change and reads its values into a typed record. */
    ParsedChange parse(PushChange pushChange);

    /**
     * Returns the current version of each resource whose base version is not its current version, and of each
     * resource that a create would make again. Rejects a change that can never apply, such as one to a missing
     * resource or to another user's. Rules that span several resources are checked by {@link SyncRules}.
     * {@link SyncService} applies nothing of an operation that has a conflict. The changes are all of one type.
     */
    List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes);

    /**
     * Applies one change and returns the entry to record in the change log, or nothing when a parent deleted earlier
     * in the same operation already took the resource with it. {@link #findConflicts} found an updated or deleted
     * resource stored before the operation, so one that is missing now went with its parent. A create whose parent is
     * missing now is skipped only when {@code storedParents} has that parent.
     */
    Optional<SyncChange> apply(User user, ParsedChange change, StoredParents storedParents);

    /** The resources that a create is made under, which must be stored when it is applied. None by default. */
    default List<ResourceKey> parentsOf(ParsedChange change) {
        return List.of();
    }

    /** Returns which of the IDs name a stored resource of this type. A handler whose type is a parent answers it. */
    default Set<UUID> findStoredIds(Collection<UUID> ids) {
        return Set.of();
    }

    /**
     * Returns the ID of every resource of this type that the user has, for a device's first sync. A resource that
     * belongs to another one of the type, such as a set of a drop group, comes after it.
     */
    List<UUID> findIds(User user);

    /** Returns the IDs of one of the handler's types. A handler of several types overrides it. */
    default List<UUID> findIds(User user, SyncResourceType resourceType) {
        return findIds(user);
    }

    /**
     * Returns the current state of each listed resource that the user still has.
     * A deleted or missing ID is left out, and {@link SyncService} builds its state from the change log.
     */
    List<PullResource> readStates(User user, List<UUID> resourceIds);

    /** Returns the states of one of the handler's types. A handler of several types overrides it. */
    default List<PullResource> readStates(User user, SyncResourceType resourceType, List<UUID> resourceIds) {
        return readStates(user, resourceIds);
    }
}
