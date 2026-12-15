package com.liftcode.liftcode_server.account.service;

import com.liftcode.liftcode_server.account.domain.AccountDeletionJob;
import com.liftcode.liftcode_server.account.repository.AccountDeletionJobRepository;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that deleting a user and storing the remaining work commit together. The tests need real commits and
 * rollbacks, so they run without a test transaction and delete the data they create.
 */
@SpringBootTest
class UserDeletionServiceTest {

    @Autowired
    private UserDeletionService userDeletionService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountDeletionJobRepository jobRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID userId;

    @BeforeEach
    void setUp() {
        userId = userRepository.save(new User("Deletion tester")).getId();
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.execute("drop table if exists deletion_blocker");
        jdbcTemplate.update("delete from account_deletion_jobs where user_id = ?", userId);
        jdbcTemplate.update("delete from users where id = ?", userId);
    }

    @Test
    @DisplayName("사용자를 지우면 외부 서비스에 할 일이 함께 저장된다")
    void storeJobWithDeletion() {
        userDeletionService.deleteUser(userId, "apple-refresh");

        assertThat(userRepository.existsById(userId)).isFalse();
        assertThat(jobs()).singleElement()
                .satisfies(job -> assertThat(job.getAppleRefreshToken()).isEqualTo("apple-refresh"));
    }

    @Test
    @DisplayName("사용자 삭제가 DB 에서 실패하면 할 일도 남지 않는다")
    void rollBackJobWhenDeletionFails() {
        jdbcTemplate.execute("create table deletion_blocker (user_id uuid references users)");
        jdbcTemplate.update("insert into deletion_blocker values (?)", userId);

        assertThatThrownBy(() -> userDeletionService.deleteUser(userId, "apple-refresh"))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(userRepository.existsById(userId)).isTrue();
        assertThat(jobs()).isEmpty();
    }

    @Test
    @DisplayName("같은 사용자를 동시에 지워도 모두 성공하고 할 일은 하나만 저장된다")
    void concurrentDeletionsStoreOneJob() throws Exception {
        int requests = 8;
        try (ExecutorService executor = Executors.newFixedThreadPool(requests)) {
            Callable<Void> deletion = () -> {
                userDeletionService.deleteUser(userId, null);
                return null;
            };
            for (Future<Void> result : executor.invokeAll(Collections.nCopies(requests, deletion))) {
                result.get(10, SECONDS);
            }
        }

        assertThat(userRepository.existsById(userId)).isFalse();
        assertThat(jobs()).hasSize(1);
    }

    private List<AccountDeletionJob> jobs() {
        return jobRepository.findAll().stream().filter(job -> job.getUserId().equals(userId)).toList();
    }
}
