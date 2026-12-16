package com.liftcode.liftcode_server.goal.repository;

import com.liftcode.liftcode_server.goal.domain.Goal;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface GoalRepository extends JpaRepository<Goal, UUID> {

    @Query("select g.id from Goal g where g.user = :user")
    List<UUID> findIds(User user);
}
