package com.liftcode.liftcode_server.workout.repository;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.Workout;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface WorkoutRepository extends JpaRepository<Workout, UUID> {

    /** Returns the user's workouts of the listed program items. */
    @Query("select w from Workout w where w.programItem.id in :itemIds and w.user = :user")
    List<Workout> findAllForItems(@Param("user") User user, @Param("itemIds") Collection<UUID> itemIds);

    @Query("select w.id from Workout w where w.user = :user")
    List<UUID> findIds(User user);
}
