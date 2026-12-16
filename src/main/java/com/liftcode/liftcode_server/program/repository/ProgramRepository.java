package com.liftcode.liftcode_server.program.repository;

import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface ProgramRepository extends JpaRepository<Program, UUID> {

    @Query("select p.id from Program p where p.user = :user")
    List<UUID> findIds(User user);
}
