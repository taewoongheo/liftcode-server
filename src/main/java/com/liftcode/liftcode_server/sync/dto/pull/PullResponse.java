package com.liftcode.liftcode_server.sync.dto.pull;

import java.util.List;

/**
 * @param lastSequence the sequence of the last operation, or the request's afterSequence when there is none
 * @param resources    one current state for each resource the operations changed, in the order they first appear,
 *                     except a child row that the database deleted along with its parent
 */
public record PullResponse(
        Long lastSequence,
        List<PullOperation> operations,
        List<PullResource> resources) {}
