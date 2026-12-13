package com.liftcode.liftcode_server.setting.repository;

import com.liftcode.liftcode_server.setting.domain.WorkoutSetting;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WorkoutSettingRepository extends JpaRepository<WorkoutSetting, UUID> {

    Optional<WorkoutSetting> findByUser(User user);
}
