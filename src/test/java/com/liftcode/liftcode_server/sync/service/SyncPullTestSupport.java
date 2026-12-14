package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.domain.DeviceStateId;
import com.liftcode.liftcode_server.sync.domain.SyncDeviceState;
import com.liftcode.liftcode_server.sync.dto.pull.PullRequest;
import com.liftcode.liftcode_server.sync.dto.pull.PullResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushOperation;
import com.liftcode.liftcode_server.sync.dto.push.PushRequest;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.repository.SyncDeviceStateRepository;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Shared helpers for {@link SyncService#pull} tests. The change log is built with pushes,
 * and each push and pull starts from a cleared persistence context, as separate requests would.
 */
public abstract class SyncPullTestSupport extends SyncPushTestSupport {

    @Autowired
    protected SyncDeviceStateRepository syncDeviceStateRepository;

    /** Pushes one operation from the given device and returns its sequence. */
    protected long pushFrom(User user, UUID deviceId, Instant occurredAt, PushChange... changes) {
        PushResponse response = syncService.push(user.getId(), new PushRequest(deviceId, List.of(
                new PushOperation(UUID.randomUUID(), occurredAt, List.of(changes)))));
        flushAndClear();
        return response.results().get(0).sequence();
    }

    /** Pushes one operation from a new device and returns its sequence. */
    protected long pushed(User user, PushChange... changes) {
        return pushFrom(user, UUID.randomUUID(), Instant.now(), changes);
    }

    protected PullResponse pull(User user, UUID deviceId, Long afterSequence) {
        PullResponse response = syncService.pull(user.getId(), new PullRequest(deviceId, afterSequence));
        flushAndClear();
        return response;
    }

    protected SyncDeviceState findDeviceState(User user, UUID deviceId) {
        return syncDeviceStateRepository.findById(new DeviceStateId(user.getId(), deviceId)).orElseThrow();
    }
}
