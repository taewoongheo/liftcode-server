package com.liftcode.liftcode_server.warmup.repository;

import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.warmup.domain.WarmupDefaultScheme;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WarmupDefaultSchemeRepository extends JpaRepository<WarmupDefaultScheme, UUID> {

    Optional<WarmupDefaultScheme> findByUser(User user);

    @Query("select w.id from WarmupDefaultScheme w where w.user = :user")
    List<UUID> findIds(User user);
}
