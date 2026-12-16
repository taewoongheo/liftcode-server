package com.liftcode.liftcode_server.gym.repository;

import com.liftcode.liftcode_server.gym.domain.GymSelection;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GymSelectionRepository extends JpaRepository<GymSelection, UUID> {

    Optional<GymSelection> findByUser(User user);

    @Query("select g.id from GymSelection g where g.user = :user")
    List<UUID> findIds(User user);
}
