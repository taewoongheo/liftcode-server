package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import jakarta.annotation.Nullable;
import org.springframework.data.repository.CrudRepository;

import java.util.Set;
import java.util.UUID;

/**
 * The parents named by an operation's creates that were stored before any change of the operation was applied.
 * A parent that is in this set but missing when its child is created was deleted earlier in the same operation,
 * directly or along with its own parent, so the create is skipped. A parent that is not in this set was never
 * stored, or is created later in the operation, and the create is rejected.
 */
public record StoredParents(Set<ResourceKey> keys) {

    public static final StoredParents NONE = new StoredParents(Set.of());

    public boolean contains(ResourceKey key) {
        return keys.contains(key);
    }

    /** Whether the parent was stored before the operation and is gone now, deleted earlier in the operation. */
    public boolean isDeleted(SyncResourceType type, @Nullable UUID parentId, CrudRepository<?, UUID> repository) {
        return parentId != null && keys.contains(new ResourceKey(type, parentId)) && !repository.existsById(parentId);
    }
}
