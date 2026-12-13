package com.liftcode.liftcode_server.log.repository;

import com.liftcode.liftcode_server.log.domain.ExerciseLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ExerciseLogRepository extends JpaRepository<ExerciseLog, UUID> {

    boolean existsByIdIn(Collection<UUID> ids);

    /** Returns the exercises of the logs, each log's in order. */
    @Query("select e from ExerciseLog e where e.workoutLog.id in :logIds order by e.position")
    List<ExerciseLog> findAllInLogs(Collection<UUID> logIds);
}
