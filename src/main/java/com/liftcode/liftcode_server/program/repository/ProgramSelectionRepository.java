package com.liftcode.liftcode_server.program.repository;

import com.liftcode.liftcode_server.program.domain.ProgramSelection;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ProgramSelectionRepository extends JpaRepository<ProgramSelection, UUID> {

    Optional<ProgramSelection> findByUser(User user);
}
