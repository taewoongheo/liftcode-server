package com.liftcode.liftcode_server.account.repository;

import com.liftcode.liftcode_server.account.domain.AccountDeletionJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

/**
 * Each update commits on its own, so a step that is done stays done when a later one fails.
 */
public interface AccountDeletionJobRepository extends JpaRepository<AccountDeletionJob, UUID> {

    List<AccountDeletionJob> findAllByOrderByCreatedAt();

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AccountDeletionJob j set j.appleRefreshToken = null where j.id = :id")
    int clearAppleRefreshToken(@Param("id") UUID id);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update AccountDeletionJob j set j.revenueCatDeleted = true where j.id = :id")
    int markRevenueCatDeleted(@Param("id") UUID id);

    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from AccountDeletionJob j "
            + "where j.id = :id and j.appleRefreshToken is null and j.revenueCatDeleted = true")
    int deleteIfFinished(@Param("id") UUID id);
}
