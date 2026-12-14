package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;

/**
 * A pushed change that a {@link SyncHandler} has validated. {@link SyncService} passes it back
 * to the handler for the same resource type.
 */
public interface ParsedChange {

    PushChange pushChange();
}
