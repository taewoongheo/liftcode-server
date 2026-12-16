package com.liftcode.liftcode_server.body.repository;

import com.liftcode.liftcode_server.body.domain.MeasurementSetting;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MeasurementSettingRepository extends JpaRepository<MeasurementSetting, UUID> {

    Optional<MeasurementSetting> findByUser(User user);

    @Query("select m.id from MeasurementSetting m where m.user = :user")
    List<UUID> findIds(User user);
}
