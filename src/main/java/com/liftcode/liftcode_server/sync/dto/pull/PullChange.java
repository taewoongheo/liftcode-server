package com.liftcode.liftcode_server.sync.dto.pull;

import com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;

import java.util.Map;
import java.util.UUID;

public record PullChange(
        SyncResourceType resourceType,
        UUID resourceId,
        SyncChangeKind changeKind,
        int version,
        Map<String, Object> values) {}
