package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.PushChange;
import com.liftcode.liftcode_server.sync.dto.ResourceVersion;
import com.liftcode.liftcode_server.user.domain.User;

import java.util.List;

/**
 * Handles the pushed changes of one resource type. {@link SyncService} calls every method
 * inside its transaction, and passes only the changes this handler parsed.
 */
interface SyncHandler {

    /** The resource type this handler handles. */
    SyncResourceType resourceType();

    /** Validates one change and reads its values into a typed record. */
    ParsedChange parse(PushChange pushChange);

    /**
     * Returns the current version of each resource whose change conflicts with the stored state.
     * Rejects a change that can never apply, such as one to another user's resource.
     */
    List<ResourceVersion> findConflicts(User user, List<ParsedChange> changes);

    /** Applies one change and returns the entry to record in the change log. */
    SyncChange apply(User user, ParsedChange change);
}
