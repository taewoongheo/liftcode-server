package com.liftcode.liftcode_server.account.service;

import com.liftcode.liftcode_server.account.domain.AccountDeletionJob;
import com.liftcode.liftcode_server.account.repository.AccountDeletionJobRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
@Transactional
class AccountDeletionJobRunnerTest {

    private static final ResourceAccessException OUTAGE = new ResourceAccessException("timed out");

    @Autowired
    private AccountDeletionJobRunner runner;

    @Autowired
    private AccountDeletionJobRepository jobRepository;

    @MockitoBean
    private AppleAccountClient appleAccountClient;

    @MockitoBean
    private RevenueCatClient revenueCatClient;

    private final UUID userId = UUID.randomUUID();

    @Test
    @DisplayName("Apple 과 RevenueCat 이 모두 끝나면 할 일을 지운다")
    void deleteFinishedJob() {
        jobRepository.save(new AccountDeletionJob(userId, "apple-refresh"));

        runner.run();

        verify(appleAccountClient).revoke("apple-refresh");
        verify(revenueCatClient).deleteCustomer(userId);
        assertThat(jobRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Apple 로그인 사용자가 아니면 RevenueCat 에서만 지운다")
    void skipAppleForGoogleUser() {
        jobRepository.save(new AccountDeletionJob(userId, null));

        runner.run();

        verify(appleAccountClient, never()).revoke(any());
        assertThat(jobRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("RevenueCat 만 실패하면 다음 실행에서 RevenueCat 만 다시 시도한다")
    void retryOnlyFailedStep() {
        jobRepository.save(new AccountDeletionJob(userId, "apple-refresh"));
        doThrow(OUTAGE).doThrow(OUTAGE).doNothing().when(revenueCatClient).deleteCustomer(userId);

        runner.run();
        runner.run();

        assertThat(jobRepository.findAll()).singleElement().satisfies(job -> {
            assertThat(job.getAppleRefreshToken()).isNull();
            assertThat(job.isRevenueCatDeleted()).isFalse();
        });

        runner.run();

        verify(appleAccountClient, times(1)).revoke("apple-refresh");
        verify(revenueCatClient, times(3)).deleteCustomer(userId);
        assertThat(jobRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("Apple 이 실패해도 RevenueCat 은 처리하고, 다음 실행에서 Apple 만 다시 시도한다")
    void continueWhenAppleFails() {
        jobRepository.save(new AccountDeletionJob(userId, "apple-refresh"));
        doThrow(OUTAGE).doNothing().when(appleAccountClient).revoke("apple-refresh");

        runner.run();

        assertThat(jobRepository.findAll()).singleElement().satisfies(job -> {
            assertThat(job.getAppleRefreshToken()).isEqualTo("apple-refresh");
            assertThat(job.isRevenueCatDeleted()).isTrue();
        });

        runner.run();

        verify(appleAccountClient, times(2)).revoke("apple-refresh");
        verify(revenueCatClient, times(1)).deleteCustomer(userId);
        assertThat(jobRepository.findAll()).isEmpty();
    }

    @Test
    @DisplayName("한 사용자의 할 일이 실패해도 다른 사용자의 할 일은 처리한다")
    void failureDoesNotBlockOtherJobs() {
        UUID otherUserId = UUID.randomUUID();
        jobRepository.save(new AccountDeletionJob(userId, null));
        jobRepository.save(new AccountDeletionJob(otherUserId, null));
        doThrow(OUTAGE).when(revenueCatClient).deleteCustomer(userId);
        doNothing().when(revenueCatClient).deleteCustomer(otherUserId);

        runner.run();

        assertThat(jobRepository.findAll()).extracting(AccountDeletionJob::getUserId).containsExactly(userId);
    }
}
