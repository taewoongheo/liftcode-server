package com.liftcode.liftcode_server.body.repository;

import com.liftcode.liftcode_server.body.domain.UserBodyProfile;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface UserBodyProfileRepository extends JpaRepository<UserBodyProfile, UUID> {

    Optional<UserBodyProfile> findByUser(User user);
}
