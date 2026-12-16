package com.liftcode.liftcode_server.gym.repository;

import com.liftcode.liftcode_server.gym.domain.Gym;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface GymRepository extends JpaRepository<Gym, UUID> {

    @Query("select g.id from Gym g where g.user = :user")
    List<UUID> findIds(User user);
}
