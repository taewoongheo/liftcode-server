package com.liftcode.liftcode_server.gym.repository;

import com.liftcode.liftcode_server.gym.domain.GymEquipmentWeightSetting;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface GymEquipmentWeightSettingRepository extends JpaRepository<GymEquipmentWeightSetting, UUID> {

    /** Returns the weight settings of the listed gyms that the user owns. */
    @Query("select s from GymEquipmentWeightSetting s where s.gym.id in :gymIds and s.gym.user = :user")
    List<GymEquipmentWeightSetting> findAllForGyms(@Param("user") User user, @Param("gymIds") Collection<UUID> gymIds);

    @Query("select g.id from GymEquipmentWeightSetting g where g.gym.user = :user")
    List<UUID> findIds(User user);
}
