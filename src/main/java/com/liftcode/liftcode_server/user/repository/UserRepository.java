package com.liftcode.liftcode_server.user.repository;

import com.liftcode.liftcode_server.user.domain.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findForUpdateById(UUID id);

    @Lock(LockModeType.PESSIMISTIC_READ)
    Optional<User> findForShareById(UUID id);
}
