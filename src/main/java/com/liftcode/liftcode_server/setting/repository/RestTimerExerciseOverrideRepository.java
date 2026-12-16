package com.liftcode.liftcode_server.setting.repository;

import com.liftcode.liftcode_server.setting.domain.RestTimerExerciseOverride;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface RestTimerExerciseOverrideRepository extends JpaRepository<RestTimerExerciseOverride, UUID> {

    List<RestTimerExerciseOverride> findAllByUserAndExerciseIdIn(User user, Collection<String> exerciseIds);

    @Query("select r.id from RestTimerExerciseOverride r where r.user = :user")
    List<UUID> findIds(User user);
}
