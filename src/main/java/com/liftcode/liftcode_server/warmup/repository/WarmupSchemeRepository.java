package com.liftcode.liftcode_server.warmup.repository;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.warmup.domain.WarmupScheme;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface WarmupSchemeRepository extends JpaRepository<WarmupScheme, UUID> {

    List<WarmupScheme> findAllByUserAndExerciseKeyIn(User user, Collection<String> exerciseKeys);
}
