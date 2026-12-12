package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;

import java.util.UUID;

/** Names one synced resource. IDs are unique within a type. */
public record ResourceKey(SyncResourceType resourceType, UUID resourceId) {}
