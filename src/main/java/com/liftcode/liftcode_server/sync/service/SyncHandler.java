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
     * Returns the current version of each resource whose change conflicts with the stored state: its base version
     * is not the current version, or another device's stored changes would break a rule together with this
     * operation, such as two exercises at one sort key. Rejects a change that can never apply, such as one to
     * another user's resource. {@link SyncService} applies nothing of an operation that has a conflict.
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
