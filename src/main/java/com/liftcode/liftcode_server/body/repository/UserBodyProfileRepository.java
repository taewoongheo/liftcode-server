package com.liftcode.liftcode_server.body.repository;

import com.liftcode.liftcode_server.body.domain.UserBodyProfile;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserBodyProfileRepository extends JpaRepository<UserBodyProfile, UUID> {

    Optional<UserBodyProfile> findByUser(User user);

    @Query("select u.id from UserBodyProfile u where u.user = :user")
    List<UUID> findIds(User user);
}
