package com.liftcode.liftcode_server.sync.dto.initial;

import com.liftcode.liftcode_server.sync.dto.pull.PullResource;

import java.util.List;

/**
 * Everything a user has, for a device that has none of it.
 *
 * @param lastSequence the last change that the resources include; the device pulls the changes after it
 * @param resources    the current state of each resource, a parent before its children
 */
public record InitialSyncResponse(long lastSequence, List<PullResource> resources) {}
