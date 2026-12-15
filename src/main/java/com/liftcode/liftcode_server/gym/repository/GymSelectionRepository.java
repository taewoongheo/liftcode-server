package com.liftcode.liftcode_server.gym.repository;

import com.liftcode.liftcode_server.gym.domain.GymSelection;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface GymSelectionRepository extends JpaRepository<GymSelection, UUID> {

    Optional<GymSelection> findByUser(User user);
}
