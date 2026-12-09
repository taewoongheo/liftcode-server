package com.liftcode.liftcode_server.workout.repository;

import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.workout.domain.Workout;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface WorkoutRepository extends JpaRepository<Workout, UUID> {

    boolean existsByProgramItem(ProgramItem programItem);
}
