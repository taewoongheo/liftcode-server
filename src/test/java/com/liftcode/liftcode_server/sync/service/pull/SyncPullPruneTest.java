package com.liftcode.liftcode_server.sync.service.pull;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.SyncChangeLog;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.initial.InitialSyncResponse;
import com.liftcode.liftcode_server.sync.dto.pull.PullOperation;
import com.liftcode.liftcode_server.sync.dto.push.PushOperation;
import com.liftcode.liftcode_server.sync.dto.push.PushRequest;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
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
    @DisplayName("기기가 받은 항목 중 30일이 지난 것만 값을 비운다")
    void clearEntriesOlderThanRetention() {
        User user = newUser();
        long old = pushedDaysAgo(user, 40);
        long lessOld = pushedDaysAgo(user, 31);
        long recent = pushedDaysAgo(user, 29);

        pull(user, phone, recent);

        assertThat(clearedSequences(user)).containsExactly(old, lessOld);
        assertThat(storedSequences(user)).containsExactly(old, lessOld, recent);
    }

    @Test
    @DisplayName("다른 사용자의 항목은 비우지 않는다")
    void keepOtherUsersEntries() {
        User user = newUser();
        User other = newUser();
        pushedDaysAgo(other, 40);
        long entry = pushedDaysAgo(user, 40);

        pull(user, phone, entry);

        assertThat(clearedSequences(user)).containsExactly(entry);
        assertThat(clearedSequences(other)).isEmpty();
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
    @DisplayName("값을 비운 항목을 받지 못한 기기는 거부하고, 첫 동기화 뒤에는 다시 pull 한다")
    void rejectDeviceThatMissedClearedEntry() {
        User user = newUser();
        long first = pushedDaysAgo(user, 50);
        pushedDaysAgo(user, 40);
        long last = pushedDaysAgo(user, 1);
        pull(user, phone, last);

        // The app does a first sync when the message starts with "After sequence".
        assertThatThrownBy(() -> pull(user, tablet, first))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageStartingWith("After sequence is behind the cleared change log");

        InitialSyncResponse initial = readAll(user);
        assertThat(initial.lastSequence()).isEqualTo(last);
        assertThat(initial.resources()).hasSize(3);
        assertThat(pull(user, tablet, initial.lastSequence()).operations()).isEmpty();
    }

    @Test
    @DisplayName("값을 비운 마지막 항목까지 받은 기기는 거부하지 않고 남은 항목을 준다")
    void acceptDeviceThatHasEveryClearedEntry() {
        User user = newUser();
        pushedDaysAgo(user, 50);
        long lastCleared = pushedDaysAgo(user, 40);
        long remaining = pushedDaysAgo(user, 1);
        pull(user, phone, remaining);

        assertThat(pull(user, tablet, lastCleared).operations())
                .extracting(PullOperation::sequence).containsExactly(remaining);
    }

    @Test
    @DisplayName("모든 항목의 값을 비운 뒤에도 pull 과 첫 동기화가 마지막 sequence 를 안다")
    void rememberLastSequenceWhenEveryEntryIsCleared() {
        User user = newUser();
        long last = pushedDaysAgo(user, 40);
        pull(user, phone, last);
        assertThat(clearedSequences(user)).containsExactly(last);

        assertThat(pull(user, phone, last).lastSequence()).isEqualTo(last);
        assertThat(readAll(user).lastSequence()).isEqualTo(last);
    }

    @Test
    @DisplayName("값을 비운 항목의 operation 을 다시 보내면 다시 적용하지 않고 처음 결과를 준다")
    void returnFirstResultWhenClearedOperationIsRetried() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        // The phone pushes a program and never receives the response.
        PushRequest create = new PushRequest(phone, List.of(new PushOperation(
                UUID.randomUUID(), Instant.now(), List.of(programCreate(programId, programValues("Program"))))));
        PushResult first = syncService.push(user.getId(), create).results().get(0);
        flushAndClear();
        receivedDaysAgo(first.sequence(), 40);
        // The tablet clears it, then deletes the program.
        pull(user, tablet, first.sequence());
        push(user, programDelete(programId, 0));
        flushAndClear();

        PushResult retried = syncService.push(user.getId(), create).results().get(0);
        flushAndClear();

        assertThat(retried).isEqualTo(first);
        assertThat(programRepository.findById(programId)).isEmpty();
    }

    /** Pushes a new program, as if the server had received it the given number of days ago. */
    private long pushedDaysAgo(User user, int days) {
        long sequence = pushed(user, programCreate(programValues("Program")));
        receivedDaysAgo(sequence, days);
        return sequence;
    }

    private void receivedDaysAgo(long sequence, int days) {
        em.createNativeQuery("update sync_change_log set created_at = :createdAt where sequence = :sequence")
                .setParameter("createdAt", Instant.now().minus(Duration.ofDays(days)))
                .setParameter("sequence", sequence)
                .executeUpdate();
        flushAndClear();
    }

    private List<Long> storedSequences(User user) {
        return syncChangeLogRepository.findPullSequences(user, 0).stream().map(SyncChangeLog::getSequence).toList();
    }

    /** Returns the user's entries whose creates no longer carry the values the server applied. */
    private List<Long> clearedSequences(User user) {
        return syncChangeLogRepository.findPullSequences(user, 0).stream()
                .filter(entry -> entry.getChanges().stream().map(SyncChange::values).allMatch(values -> values.isEmpty()))
                .map(SyncChangeLog::getSequence)
                .toList();
    }

    private InitialSyncResponse readAll(User user) {
        InitialSyncResponse response = syncService.readAll(user.getId());
        flushAndClear();
        return response;
    }
}
