package com.liftcode.liftcode_server.body.repository;

import com.liftcode.liftcode_server.body.domain.MeasurementSetting;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface MeasurementSettingRepository extends JpaRepository<MeasurementSetting, UUID> {

    Optional<MeasurementSetting> findByUser(User user);
}
