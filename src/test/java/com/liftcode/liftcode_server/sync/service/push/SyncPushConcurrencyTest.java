package com.liftcode.liftcode_server.sync.service.push;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushOperation;
import com.liftcode.liftcode_server.sync.dto.push.PushRequest;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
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
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/**
 * Verifies concurrent pushes for the same user.
 * The two transactions must actually compete, so the tests run without a test transaction
 * and delete the data they create.
 */
@SpringBootTest
class SyncPushConcurrencyTest {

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
        // sync_change_log 는 user_id 의 ON DELETE CASCADE 로 함께 지워진다.
        jdbcTemplate.update("delete from users where id = ?", user.getId());
    }

    @Test
    @DisplayName("앞의 push 가 커밋되기 전에 같은 operation 을 재시도하면, 커밋을 기다린 뒤 처음과 같은 APPLIED 결과를 돌려준다")
    void concurrentRetryReturnsRecordedResult() throws Exception {
        PushRequest request = createProgramRequest(UUID.randomUUID());

        Responses responses = pushWhileFirstIsUncommitted(request, request);

        assertThat(responses.second().results().get(0).status()).isEqualTo(APPLIED);
        assertThat(responses.second().results()).isEqualTo(responses.first().results());
    }

    @Test
    @DisplayName("앞의 push 가 커밋되기 전에 다른 operation 이 같은 리소스를 만들면, 커밋을 기다린 뒤 CONFLICT 로 응답한다")
    void concurrentCreateOfSameResourceConflicts() throws Exception {
        UUID programId = UUID.randomUUID();

        Responses responses = pushWhileFirstIsUncommitted(
                createProgramRequest(programId),
                createProgramRequest(programId));

        PushResult result = responses.second().results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactlyElementsOf(responses.first().results().get(0).resources());
    }

    /**
     * Applies {@code first} and holds its transaction open, then sends {@code second}.
     * Once {@code second} is waiting for a lock, commits {@code first} and returns both responses.
     */
    private Responses pushWhileFirstIsUncommitted(PushRequest first, PushRequest second) throws Exception {
        CountDownLatch firstApplied = new CountDownLatch(1);
        CountDownLatch commitFirst = new CountDownLatch(1);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        try {
            Future<PushResponse> firstResponse = executor.submit(() -> transaction.execute(status -> {
                PushResponse response = syncService.push(user.getId(), first);
                firstApplied.countDown();
                await(commitFirst);
                return response;
            }));
            assertThat(firstApplied.await(TIMEOUT_SECONDS, SECONDS)).isTrue();

            Future<PushResponse> secondResponse = executor.submit(() -> syncService.push(user.getId(), second));
            awaitLockWait();
            commitFirst.countDown();

            return new Responses(
                    firstResponse.get(TIMEOUT_SECONDS, SECONDS),
                    secondResponse.get(TIMEOUT_SECONDS, SECONDS));
        } finally {
            commitFirst.countDown();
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
        fail("두 번째 push 가 락을 기다리지 않았습니다.");
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(TIMEOUT_SECONDS, SECONDS)) {
                throw new IllegalStateException("커밋 신호를 받지 못했습니다.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private static PushRequest createProgramRequest(UUID programId) {
        PushChange change = new PushChange(PROGRAM, programId, CREATE, null,
                Map.of("name", "ProgramA", "progressStartedAt", "2026-11-26T09:00:00Z"));
        return new PushRequest(UUID.randomUUID(), List.of(
                new PushOperation(UUID.randomUUID(), Instant.now(), List.of(change))));
    }

    private record Responses(PushResponse first, PushResponse second) {}
}
