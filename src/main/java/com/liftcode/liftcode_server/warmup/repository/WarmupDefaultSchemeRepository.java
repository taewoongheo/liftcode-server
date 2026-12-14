package com.liftcode.liftcode_server.warmup.repository;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.warmup.domain.WarmupDefaultScheme;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WarmupDefaultSchemeRepository extends JpaRepository<WarmupDefaultScheme, UUID> {

    Optional<WarmupDefaultScheme> findByUser(User user);
}
