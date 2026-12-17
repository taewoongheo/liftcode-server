package com.liftcode.liftcode_server.sync.service.pull;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.SyncChangeLog;
import com.liftcode.liftcode_server.sync.dto.initial.InitialSyncResponse;
import com.liftcode.liftcode_server.sync.dto.pull.PullOperation;
import com.liftcode.liftcode_server.sync.service.SyncPullTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("pull 의 change log 정리")
class SyncPullPruneTest extends SyncPullTestSupport {

    private final UUID phone = UUID.randomUUID();
    private final UUID tablet = UUID.randomUUID();

    @Test
    @DisplayName("기기가 받은 항목 중 30일이 지난 것만 지운다")
    void deleteEntriesOlderThanRetention() {
        User user = newUser();
        pushedDaysAgo(user, 40);
        pushedDaysAgo(user, 31);
        long recent = pushedDaysAgo(user, 29);

        pull(user, phone, recent);

        assertThat(storedSequences(user)).containsExactly(recent);
    }

    @Test
    @DisplayName("다른 사용자의 항목은 지우지 않는다")
    void keepOtherUsersEntries() {
        User user = newUser();
        User other = newUser();
        long othersEntry = pushedDaysAgo(other, 40);
        long entry = pushedDaysAgo(user, 40);

        pull(user, phone, entry);

        assertThat(storedSequences(user)).isEmpty();
        assertThat(storedSequences(other)).containsExactly(othersEntry);
    }

    @Test
    @DisplayName("오래 쉰 기기가 응답을 받지 못해도 같은 커서로 다시 받는다")
    void keepOldEntriesTheDeviceHasNotConfirmed() {
        User user = newUser();
        long received = pushedDaysAgo(user, 41);
        long notReceived = pushedDaysAgo(user, 40);

        pull(user, phone, received);

        assertThat(pull(user, phone, received).operations())
                .extracting(PullOperation::sequence).containsExactly(notReceived);
    }

    @Test
    @DisplayName("지운 항목을 받지 못한 기기는 거부하고, 첫 동기화 뒤에는 다시 pull 한다")
    void rejectDeviceThatMissedDeletedEntry() {
        User user = newUser();
        long first = pushedDaysAgo(user, 50);
        pushedDaysAgo(user, 40);
        long last = pushedDaysAgo(user, 1);
        pull(user, phone, last);

        // The app does a first sync when the message starts with "After sequence".
        assertThatThrownBy(() -> pull(user, tablet, first))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageStartingWith("After sequence is behind the deleted change log");

        InitialSyncResponse initial = readAll(user);
        assertThat(initial.lastSequence()).isEqualTo(last);
        assertThat(initial.resources()).hasSize(3);
        assertThat(pull(user, tablet, initial.lastSequence()).operations()).isEmpty();
    }

    @Test
    @DisplayName("지운 마지막 항목까지 받은 기기는 거부하지 않고 남은 항목을 준다")
    void acceptDeviceThatHasEveryDeletedEntry() {
        User user = newUser();
        pushedDaysAgo(user, 50);
        long lastDeleted = pushedDaysAgo(user, 40);
        long remaining = pushedDaysAgo(user, 1);
        pull(user, phone, remaining);

        assertThat(pull(user, tablet, lastDeleted).operations())
                .extracting(PullOperation::sequence).containsExactly(remaining);
    }

    @Test
    @DisplayName("항목을 모두 지운 뒤에도 pull 과 첫 동기화가 마지막 sequence 를 안다")
    void rememberLastSequenceWhenLogIsEmpty() {
        User user = newUser();
        long last = pushedDaysAgo(user, 40);
        pull(user, phone, last);
        assertThat(storedSequences(user)).isEmpty();

        assertThat(pull(user, phone, last).lastSequence()).isEqualTo(last);
        assertThat(readAll(user).lastSequence()).isEqualTo(last);
    }

    /** Pushes a new program, as if the server had received it the given number of days ago. */
    private long pushedDaysAgo(User user, int days) {
        long sequence = pushed(user, programCreate(programValues("Program")));
        em.createNativeQuery("update sync_change_log set created_at = :createdAt where sequence = :sequence")
                .setParameter("createdAt", Instant.now().minus(Duration.ofDays(days)))
                .setParameter("sequence", sequence)
                .executeUpdate();
        flushAndClear();
        return sequence;
    }

    private List<Long> storedSequences(User user) {
        return syncChangeLogRepository.findPullSequences(user, 0).stream().map(SyncChangeLog::getSequence).toList();
    }

    private InitialSyncResponse readAll(User user) {
        InitialSyncResponse response = syncService.readAll(user.getId());
        flushAndClear();
        return response;
    }
}
