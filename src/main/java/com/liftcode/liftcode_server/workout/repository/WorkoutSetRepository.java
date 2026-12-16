package com.liftcode.liftcode_server.workout.repository;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface WorkoutSetRepository extends JpaRepository<WorkoutSet, UUID> {

    /** Returns the sets of the listed workout exercises that belong to the user. */
    @Query("select s from WorkoutSet s where s.workoutExercise.id in :exerciseIds and s.workoutExercise.workout.user = :user")
    List<WorkoutSet> findAllInExercises(@Param("user") User user,
                                        @Param("exerciseIds") Collection<UUID> exerciseIds);

    /** Returns the IDs of the user's sets, the first set of a group before the others. */
    @Query("select w.id from WorkoutSet w where w.workoutExercise.workout.user = :user order by w.parentWorkoutSet.id nulls first")
    List<UUID> findIds(User user);
}
