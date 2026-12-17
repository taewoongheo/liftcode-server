package com.liftcode.liftcode_server.sync.repository;

import com.liftcode.liftcode_server.sync.domain.SyncChangeLog;
import com.liftcode.liftcode_server.user.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SyncChangeLogRepository extends JpaRepository<SyncChangeLog, Long> {

    Optional<SyncChangeLog> findByUserAndOperationId(User user, UUID operationId);

    /**
     * Returns the user's entries after {@code afterSequence}, from every device, in sequence order.
     * The {@code (user_id, sequence)} index serves this as a range scan.
     */
    @Query("select s from SyncChangeLog s " +
            "where s.user = :user and " +
            "s.sequence > :afterSequence " +
            "order by s.sequence")
    List<SyncChangeLog> findPullSequences(@Param("user") User user,
                                          @Param("afterSequence") long afterSequence);

    /** Returns the user's latest sequence, or 0 when the user has no entries. */
    @Query("select coalesce(max(s.sequence), 0) from SyncChangeLog s where s.user = :user")
    long findLatestSequence(@Param("user") User user);

    /** Returns the latest of the user's entries up to {@code lastSequence} that is older than {@code createdBefore}. */
    @Query("select max(s.sequence) from SyncChangeLog s " +
            "where s.user = :user and " +
            "s.sequence <= :lastSequence and " +
            "s.createdAt < :createdBefore")
    Optional<Long> findLatestSequenceBefore(@Param("user") User user,
                                            @Param("lastSequence") long lastSequence,
                                            @Param("createdBefore") Instant createdBefore);

    @Modifying(flushAutomatically = true)
    @Query("delete from SyncChangeLog s where s.user = :user and s.sequence <= :lastSequence")
    void deleteUpTo(@Param("user") User user, @Param("lastSequence") long lastSequence);
}
