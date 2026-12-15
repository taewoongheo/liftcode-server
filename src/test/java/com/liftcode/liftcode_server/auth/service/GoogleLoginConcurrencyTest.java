package com.liftcode.liftcode_server.auth.service;

import com.liftcode.liftcode_server.auth.GoogleIdTokens;
import com.liftcode.liftcode_server.auth.domain.IdentityProvider;
import com.liftcode.liftcode_server.auth.dto.TokenResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Verifies concurrent first sign-ins of the same Google account.
 * The two transactions must actually compete, so the tests run without a test transaction
 * and delete the data they create.
 */
@SpringBootTest
@Import(GoogleIdTokens.Config.class)
class GoogleLoginConcurrencyTest {

    private static final long TIMEOUT_SECONDS = 5;

    @Autowired
    private AuthService authService;

    @Autowired
    private UserIdentityService userIdentityService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    private final String subject = "google-sub-" + UUID.randomUUID();
    /** Unique, so that the test can count and delete the users it created. */
    private final String userName = "Tester " + subject;

    @AfterEach
    void tearDown() throws InterruptedException {
        executor.shutdownNow();
        executor.awaitTermination(TIMEOUT_SECONDS, SECONDS);
        // ON DELETE CASCADE also deletes the identity and the refresh tokens.
        jdbcTemplate.update("delete from users where name = ?", userName);
    }

    @Test
    @DisplayName("같은 계정의 첫 로그인 두 개가 겹치면, 늦은 쪽도 먼저 만들어진 사용자로 로그인한다")
    void concurrentFirstLoginsShareOneUser() throws Exception {
        Logins logins = loginWhileFirstIsUncommitted(false);

        assertThat(logins.second().userId()).isEqualTo(logins.firstUserId());
        assertThat(logins.second().refreshToken()).isNotBlank();
        assertThat(countUsers()).isEqualTo(1);
    }

    @Test
    @DisplayName("겹친 첫 로그인 중 먼저 온 쪽이 롤백되면, 늦은 쪽이 사용자를 만든다")
    void secondLoginCreatesUserWhenFirstRollsBack() throws Exception {
        Logins logins = loginWhileFirstIsUncommitted(true);

        assertThat(logins.second().userId()).isNotEqualTo(logins.firstUserId());
        assertThat(countUsers()).isEqualTo(1);
    }

    /**
     * Creates the user in a transaction that stays open, then signs in with the same account.
     * Once the sign-in is waiting for a lock, ends the first transaction and returns both results.
     */
    private Logins loginWhileFirstIsUncommitted(boolean rollBackFirst) throws Exception {
        CountDownLatch firstCreated = new CountDownLatch(1);
        CountDownLatch endFirst = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        String idToken = GoogleIdTokens.sign(subject, claims -> claims.claim("name", userName));

        try {
            Future<UUID> firstUserId = executor.submit(() -> transaction.execute(status -> {
                UUID userId = userIdentityService.findOrCreateUser(IdentityProvider.GOOGLE, subject, userName).getId();
                firstCreated.countDown();
                await(endFirst);
                if (rollBackFirst) {
                    status.setRollbackOnly();
                }
                return userId;
            }));
            assertThat(firstCreated.await(TIMEOUT_SECONDS, SECONDS)).isTrue();

            Future<TokenResponse> second = executor.submit(() -> authService.loginWithGoogle(idToken));
            awaitLockWait();
            endFirst.countDown();

            return new Logins(
                    firstUserId.get(TIMEOUT_SECONDS, SECONDS),
                    second.get(TIMEOUT_SECONDS, SECONDS));
        } finally {
            endFirst.countDown();
        }
    }

    private int countUsers() {
        return jdbcTemplate.queryForObject("select count(*) from users where name = ?", Integer.class, userName);
    }

    /** Waits until a database session is waiting for a lock. */
    private void awaitLockWait() throws InterruptedException {
        long deadline = System.nanoTime() + SECONDS.toNanos(TIMEOUT_SECONDS);
        while (System.nanoTime() < deadline) {
            Integer waiting = jdbcTemplate.queryForObject("""
                    select count(*) from pg_stat_activity
                    where datname = current_database() and wait_event_type = 'Lock'
                    """, Integer.class);
            if (waiting != null && waiting > 0) {
                return;
            }
            Thread.sleep(10);
        }
        fail("두 번째 로그인이 락을 기다리지 않았습니다.");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(TIMEOUT_SECONDS, SECONDS)) {
                throw new IllegalStateException("Timed out waiting for the other login");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private record Logins(UUID firstUserId, TokenResponse second) {}
}
