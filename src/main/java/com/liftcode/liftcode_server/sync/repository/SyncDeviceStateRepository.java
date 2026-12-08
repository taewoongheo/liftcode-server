package com.liftcode.liftcode_server.sync.repository;

import com.liftcode.liftcode_server.sync.domain.DeviceStateId;
import com.liftcode.liftcode_server.sync.domain.SyncDeviceState;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SyncDeviceStateRepository extends JpaRepository<SyncDeviceState, DeviceStateId> {
}
