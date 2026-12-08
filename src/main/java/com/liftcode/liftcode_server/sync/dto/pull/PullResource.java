package com.liftcode.liftcode_server.sync.dto.pull;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;

import java.time.Instant;
import java.util.UUID;

/**
 * The current state of one resource that the pulled operations changed.
 *
 * @param deletedAt null while the resource exists; for a deleted resource, the time of its delete
 * @param state     the stored fields of an existing resource. A deleted resource has no state,
 *                  and the JSON leaves the key out, which is how the client tells the two apart.
 */
public record PullResource(
        SyncResourceType resourceType,
        UUID resourceId,
        int version,
        Instant deletedAt,
        @JsonInclude(JsonInclude.Include.NON_NULL) Object state) {

    public static PullResource existing(SyncResourceType resourceType, UUID resourceId, int version, Object state) {
        return new PullResource(resourceType, resourceId, version, null, state);
    }

    public static PullResource deleted(SyncResourceType resourceType, UUID resourceId, int version, Instant deletedAt) {
        return new PullResource(resourceType, resourceId, version, deletedAt, null);
    }
}
