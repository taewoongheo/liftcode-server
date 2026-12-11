package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.user.domain.User;

import java.util.List;
import java.util.UUID;

/**
 * Handles one resource type for sync: parses and applies its pushed changes, and reads its
 * current states for pull. {@link SyncService} calls every method inside its transaction,
 * and passes only the changes this handler parsed.
 */
public interface SyncHandler {

    /** The resource type this handler handles. */
    SyncResourceType resourceType();

    /** Validates one change and reads its values into a typed record. */
    ParsedChange parse(PushChange pushChange);

    /**
     * Returns the current version of each resource whose base version is not its current version, and of each
     * resource that a create would make again. Rejects a change that can never apply, such as one to a missing
     * resource or to another user's. Rules that span several resources are checked by {@link SyncRules}.
     * {@link SyncService} applies nothing of an operation that has a conflict.
     */
    List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes);

    /** Applies one change and returns the entry to record in the change log. */
    SyncChange apply(User user, ParsedChange change);

    /**
     * Returns the current state of each listed resource that the user still has.
     * A deleted or missing ID is left out, and {@link SyncService} builds its state from the change log.
     */
    List<PullResource> readStates(User user, List<UUID> resourceIds);
}
