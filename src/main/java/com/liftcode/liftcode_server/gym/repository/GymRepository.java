package com.liftcode.liftcode_server.gym.repository;

import com.liftcode.liftcode_server.gym.domain.Gym;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface GymRepository extends JpaRepository<Gym, UUID> {
}
