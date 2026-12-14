package com.liftcode.liftcode_server.sync.dto.push;

import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;

import java.util.UUID;

public record ResourceVersion(
        SyncResourceType resourceType,
        UUID resourceId,
        int version) {}
