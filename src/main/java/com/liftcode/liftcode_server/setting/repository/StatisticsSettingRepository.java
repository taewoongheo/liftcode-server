package com.liftcode.liftcode_server.setting.repository;

import com.liftcode.liftcode_server.setting.domain.StatisticsSetting;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StatisticsSettingRepository extends JpaRepository<StatisticsSetting, UUID> {

    Optional<StatisticsSetting> findByUser(User user);

    @Query("select s.id from StatisticsSetting s where s.user = :user")
    List<UUID> findIds(User user);
}
