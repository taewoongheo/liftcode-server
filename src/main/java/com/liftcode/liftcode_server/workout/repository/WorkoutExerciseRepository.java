package com.liftcode.liftcode_server.workout.repository;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface WorkoutExerciseRepository extends JpaRepository<WorkoutExercise, UUID> {

    /** Returns the exercises of the listed workouts that belong to the user. */
    @Query("select e from WorkoutExercise e where e.workout.id in :workoutIds and e.workout.user = :user")
    List<WorkoutExercise> findAllInWorkouts(@Param("user") User user,
                                            @Param("workoutIds") Collection<UUID> workoutIds);

    @Query("select w.id from WorkoutExercise w where w.workout.user = :user")
    List<UUID> findIds(User user);
}
