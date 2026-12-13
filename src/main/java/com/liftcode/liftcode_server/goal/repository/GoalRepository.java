package com.liftcode.liftcode_server.goal.repository;

import com.liftcode.liftcode_server.goal.domain.Goal;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface GoalRepository extends JpaRepository<Goal, UUID> {
}
