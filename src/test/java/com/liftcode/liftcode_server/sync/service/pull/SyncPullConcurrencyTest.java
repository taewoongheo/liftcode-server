package com.liftcode.liftcode_server.sync.service.pull;

import com.liftcode.liftcode_server.sync.dto.initial.InitialSyncResponse;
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
import java.util.function.Supplier;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Verifies that a pull, or a first sync, reads the change log and the resource rows at one point in time.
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
        PullResponse response = readWhilePushWaits(
                () -> syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L)));

        assertThat(response.operations()).isEmpty();
    }

    @Test
    @DisplayName("첫 동기화 트랜잭션이 끝나기 전에는 같은 사용자의 push 가 커밋하지 못하고 기다린다")
    void pushWaitsForInitialSync() throws Exception {
        InitialSyncResponse response = readWhilePushWaits(() -> syncService.readAll(user.getId()));

        assertThat(response).isEqualTo(new InitialSyncResponse(0, List.of()));
    }

    @Test
    @DisplayName("pull 트랜잭션이 끝나기 전에는 같은 사용자의 다른 기기도 pull 하지 못하고 기다린다")
    void pullWaitsForPull() throws Exception {
        Supplier<PullResponse> pull = () -> syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L));

        runWhileOtherWaits(pull, pull);
    }

    /** Runs the read, checks that a push waits while its transaction is open, and returns what it read. */
    private <T> T readWhilePushWaits(Supplier<T> read) throws Exception {
        return runWhileOtherWaits(read, () -> {
            PushResponse response = syncService.push(user.getId(), createProgramRequest());
            assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
            return response;
        });
    }

    /** Runs the read, checks that the other call waits while its transaction is open, and returns what it read. */
    private <T> T runWhileOtherWaits(Supplier<T> read, Supplier<?> other) throws Exception {
        CountDownLatch hasRead = new CountDownLatch(1);
        CountDownLatch finishRead = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        try {
            Future<T> reading = executor.submit(() -> transaction.execute(status -> {
                T response = read.get();
                hasRead.countDown();
                await(finishRead);
                return response;
            }));
            assertThat(hasRead.await(TIMEOUT_SECONDS, SECONDS)).isTrue();

            Future<?> waiting = executor.submit(other::get);
            awaitLockWait();
            assertThat(waiting.isDone()).isFalse();

            finishRead.countDown();

            waiting.get(TIMEOUT_SECONDS, SECONDS);
            return reading.get(TIMEOUT_SECONDS, SECONDS);
        } finally {
            finishRead.countDown();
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
        fail("읽기의 락을 기다리지 않았습니다.");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(TIMEOUT_SECONDS, SECONDS)) {
                throw new IllegalStateException("읽기 종료 신호를 받지 못했습니다.");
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
