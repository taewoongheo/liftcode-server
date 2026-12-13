package com.liftcode.liftcode_server.setting.repository;

import com.liftcode.liftcode_server.setting.domain.StatisticsSetting;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface StatisticsSettingRepository extends JpaRepository<StatisticsSetting, UUID> {

    Optional<StatisticsSetting> findByUser(User user);
}
