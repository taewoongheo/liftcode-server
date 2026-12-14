package com.liftcode.liftcode_server.sync.service.pull;

import com.liftcode.liftcode_server.sync.dto.pull.PullRequest;
import com.liftcode.liftcode_server.sync.dto.pull.PullResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushOperation;
import com.liftcode.liftcode_server.sync.dto.push.PushRequest;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.service.SyncService;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Verifies that a pull reads the change log and the resource rows at one point in time.
 * The transactions must actually compete, so the test runs without a test transaction
 * and deletes the data it creates.
 */
@SpringBootTest
class SyncPullConcurrencyTest {

    private static final long TIMEOUT_SECONDS = 5;

    @Autowired
    private SyncService syncService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final ExecutorService executor = Executors.newFixedThreadPool(2);

    private User user;

    @BeforeEach
    void setUp() {
        user = userRepository.save(new User("tester"));
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        executor.shutdownNow();
        executor.awaitTermination(TIMEOUT_SECONDS, SECONDS);
        jdbcTemplate.update("delete from programs where user_id = ?", user.getId());
        jdbcTemplate.update("delete from sync_device_states where user_id = ?", user.getId());
        // sync_change_log 는 user_id 의 ON DELETE CASCADE 로 함께 지워진다.
        jdbcTemplate.update("delete from users where id = ?", user.getId());
    }

    @Test
    @DisplayName("pull 트랜잭션이 끝나기 전에는 같은 사용자의 push 가 커밋하지 못하고 기다린다")
    void pushWaitsForPull() throws Exception {
        CountDownLatch pulled = new CountDownLatch(1);
        CountDownLatch finishPull = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        try {
            Future<PullResponse> pull = executor.submit(() -> transaction.execute(status -> {
                PullResponse response = syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L));
                pulled.countDown();
                await(finishPull);
                return response;
            }));
            assertThat(pulled.await(TIMEOUT_SECONDS, SECONDS)).isTrue();

            Future<PushResponse> push = executor.submit(() -> syncService.push(user.getId(), createProgramRequest()));
            awaitLockWait();
            assertThat(push.isDone()).isFalse();

            finishPull.countDown();

            assertThat(pull.get(TIMEOUT_SECONDS, SECONDS).operations()).isEmpty();
            assertThat(push.get(TIMEOUT_SECONDS, SECONDS).results().get(0).status()).isEqualTo(APPLIED);
        } finally {
            finishPull.countDown();
        }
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
        fail("push 가 pull 의 락을 기다리지 않았습니다.");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(TIMEOUT_SECONDS, SECONDS)) {
                throw new IllegalStateException("pull 종료 신호를 받지 못했습니다.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static PushRequest createProgramRequest() {
        PushChange change = new PushChange(PROGRAM, UUID.randomUUID(), CREATE, null,
                Map.of("name", "ProgramA", "progressStartedAt", "2026-11-26T09:00:00Z"));
        return new PushRequest(UUID.randomUUID(), List.of(
                new PushOperation(UUID.randomUUID(), Instant.now(), List.of(change))));
    }
}
