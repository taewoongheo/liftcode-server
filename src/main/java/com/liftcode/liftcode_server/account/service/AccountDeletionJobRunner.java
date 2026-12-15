package com.liftcode.liftcode_server.account.service;

import com.liftcode.liftcode_server.account.domain.AccountDeletionJob;
import com.liftcode.liftcode_server.account.repository.AccountDeletionJobRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.TimeUnit;

/**
 * Removes deleted users from outside services. A step that fails stays in its job and runs again a minute later,
 * until it succeeds. A step can run twice when the server stops after the service answered and before the result
 * is stored; both services accept a second removal.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AccountDeletionJobRunner {

    private final AccountDeletionJobRepository jobRepository;
    private final AppleAccountClient appleAccountClient;
    private final RevenueCatClient revenueCatClient;

    /** Not transactional, so that no database connection is held while a service answers. */
    @Scheduled(fixedDelay = 1, timeUnit = TimeUnit.MINUTES)
    public void run() {
        for (AccountDeletionJob job : jobRepository.findAllByOrderByCreatedAt()) {
            if (job.getAppleRefreshToken() != null) {
                attempt(job, "Apple", () -> {
                    appleAccountClient.revoke(job.getAppleRefreshToken());
                    jobRepository.clearAppleRefreshToken(job.getId());
                });
            }
            if (!job.isRevenueCatDeleted()) {
                attempt(job, "RevenueCat", () -> {
                    revenueCatClient.deleteCustomer(job.getUserId());
                    jobRepository.markRevenueCatDeleted(job.getId());
                });
            }
            jobRepository.deleteIfFinished(job.getId());
        }
    }

    /** Logs a failure instead of throwing it, so that the other steps and jobs still run. */
    private static void attempt(AccountDeletionJob job, String service, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException e) {
            log.warn("Account deletion job {} from {} failed at {} and will be retried: {}",
                    job.getId(), job.getCreatedAt(), service, e.toString());
        }
    }
}
