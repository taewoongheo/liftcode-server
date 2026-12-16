package com.liftcode.liftcode_server.program.repository;

import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ProgramItemRepository extends JpaRepository<ProgramItem, UUID> {

    /** Returns the items of the listed programs that belong to the user. */
    @Query("select i from ProgramItem i where i.program.id in :programIds and i.program.user = :user")
    List<ProgramItem> findAllInPrograms(@Param("user") User user, @Param("programIds") Collection<UUID> programIds);

    @Query("select p.id from ProgramItem p where p.program.user = :user")
    List<UUID> findIds(User user);
}
