package com.liftcode.liftcode_server.log.repository;

import com.liftcode.liftcode_server.log.domain.RestLog;
import com.liftcode.liftcode_server.log.domain.TrainingLog;
import com.liftcode.liftcode_server.log.domain.WorkoutLog;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface TrainingLogRepository extends JpaRepository<TrainingLog, UUID> {

    @Query("select l from WorkoutLog l where l.user = :user and l.id in :ids")
    List<WorkoutLog> findWorkoutLogs(User user, Collection<UUID> ids);

    @Query("select l from RestLog l where l.user = :user and l.id in :ids")
    List<RestLog> findRestLogs(User user, Collection<UUID> ids);

    @Query("select w.id from WorkoutLog w where w.user = :user")
    List<UUID> findWorkoutLogIds(User user);

    @Query("select r.id from RestLog r where r.user = :user")
    List<UUID> findRestLogIds(User user);
}
