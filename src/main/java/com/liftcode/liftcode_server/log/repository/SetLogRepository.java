package com.liftcode.liftcode_server.log.repository;

import com.liftcode.liftcode_server.log.domain.SetLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface SetLogRepository extends JpaRepository<SetLog, UUID> {

    boolean existsByIdIn(Collection<UUID> ids);

    /** Returns the sets of the logs, each exercise's in order. */
    @Query("select s from SetLog s where s.exerciseLog.workoutLog.id in :logIds order by s.position")
    List<SetLog> findAllInLogs(Collection<UUID> logIds);
}
