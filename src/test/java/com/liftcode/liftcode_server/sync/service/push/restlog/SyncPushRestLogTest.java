package com.liftcode.liftcode_server.sync.service.push.restlog;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.log.domain.RestLog;
import com.liftcode.liftcode_server.log.repository.TrainingLogRepository;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.REST_LOG;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("휴식 기록 push")
class SyncPushRestLogTest extends SyncPushTestSupport {

    @Autowired
    private TrainingLogRepository trainingLogRepository;

    private static Map<String, Object> restDay(String programName, int position) {
        return restLogValues(UUID.randomUUID(), UUID.randomUUID(), programName, position);
    }

    private RestLog findRestLog(UUID logId) {
        return (RestLog) trainingLogRepository.findById(logId).orElseThrow();
    }

    private void assertRejected(User user, PushChange change, String message) {
        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining(message);
    }

    @Test
    @DisplayName("기록을 만들면 완료 시각과 프로그램 정보를 저장하고 버전 0 으로 모든 값을 기록한다")
    void createRestLog() {
        User user = newUser();
        UUID logId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();

        PushResponse response = push(user, restLogCreate(logId, restLogValues(programId, itemId, "  PPL  ", 3)));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(REST_LOG, logId, 0));

        RestLog log = findRestLog(logId);
        assertThat(log.getUser().getId()).isEqualTo(user.getId());
        assertThat(log.getCompletedAt()).isEqualTo(Instant.parse("2026-12-13T09:00:00Z"));
        assertThat(log.getProgramId()).isEqualTo(programId);
        assertThat(log.getProgramItemId()).isEqualTo(itemId);
        assertThat(log.getProgramNameSnapshot()).isEqualTo("PPL");
        assertThat(log.getItemPositionSnapshot()).isEqualTo(3);

        assertThat(loggedChanges(response).get(0).version()).isEqualTo(0);
        assertThat(loggedChanges(response).get(0).values())
                .containsExactlyInAnyOrderEntriesOf(restLogValues(programId, itemId, "PPL", 3));
    }

    @Test
    @DisplayName("프로그램이 반복되므로 같은 휴식일을 여러 번 완료할 수 있다")
    void completeSameRestDayAgain() {
        User user = newUser();
        Map<String, Object> values = restDay("PPL", 3);
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();

        push(user, restLogCreate(firstId, values));
        push(user, restLogCreate(secondId, values));
        flushAndClear();

        assertThat(trainingLogRepository.findAllById(List.of(firstId, secondId))).hasSize(2);
    }

    @Test
    @DisplayName("같은 ID 의 기록이 이미 있으면 CONFLICT 로 응답하고 기록을 바꾸지 않는다")
    void conflictWhenLogIdExists() {
        User user = newUser();
        UUID logId = UUID.randomUUID();
        push(user, restLogCreate(logId, restDay("PPL", 3)));
        flushAndClear();

        PushResult result = push(user, restLogCreate(logId, restDay("Upper Lower", 1))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(REST_LOG, logId, 0));
        assertThat(findRestLog(logId).getProgramNameSnapshot()).isEqualTo("PPL");
    }

    @Test
    @DisplayName("다른 사용자의 기록 ID 로 만들면 요청을 거부한다")
    void rejectIdOfAnotherUsersLog() {
        UUID logId = UUID.randomUUID();
        push(newUser(), restLogCreate(logId, restDay("PPL", 3)));
        flushAndClear();

        assertRejected(newUser(), restLogCreate(logId, restDay("PPL", 3)), "Resource belongs to another user");
    }

    @Test
    @DisplayName("운동 기록과 휴식 기록이 같은 ID 를 쓰면 이미 저장된 것으로 보지 않고 거부한다")
    void rejectIdOfOtherKindOfLog() {
        User user = newUser();
        UUID workoutLogId = UUID.randomUUID();
        UUID restLogId = UUID.randomUUID();
        push(user, workoutLogCreate(workoutLogId, workoutLogValues("Push Day", List.of())));
        push(user, restLogCreate(restLogId, restDay("PPL", 3)));
        flushAndClear();

        assertRejected(user, restLogCreate(workoutLogId, restDay("PPL", 3)), "already used by a workout log");
        assertRejected(user, workoutLogCreate(restLogId, workoutLogValues("Push Day", List.of())),
                "already used by a rest log");
    }

    @Test
    @DisplayName("기록은 수정하거나 지울 수 없다")
    void rejectUpdateAndDelete() {
        User user = newUser();
        UUID logId = UUID.randomUUID();
        push(user, restLogCreate(logId, restDay("PPL", 3)));
        flushAndClear();

        assertRejected(user, new PushChange(REST_LOG, logId, UPDATE, 0, restDay("PPL", 4)),
                "Unsupported change: REST_LOG UPDATE");
        assertRejected(user, new PushChange(REST_LOG, logId, DELETE, 0, null), "Unsupported change: REST_LOG DELETE");
    }

    @Test
    @DisplayName("생성에 기준 버전이 있으면 거부한다")
    void rejectBaseVersionOnCreate() {
        assertRejected(newUser(), new PushChange(REST_LOG, UUID.randomUUID(), CREATE, 0, restDay("PPL", 3)),
                "A create must not have a base version");
    }

    @Test
    @DisplayName("필드가 빠지거나 null 이거나, 휴식일에 없는 시작 시각을 보내면 거부한다")
    void rejectMissingOrUnknownField() {
        User user = newUser();
        for (String field : restDay("PPL", 3).keySet()) {
            Map<String, Object> missing = restDay("PPL", 3);
            missing.remove(field);
            assertRejected(user, restLogCreate(UUID.randomUUID(), missing), "field '" + field + "'");

            Map<String, Object> empty = restDay("PPL", 3);
            empty.put(field, null);
            assertRejected(user, restLogCreate(UUID.randomUUID(), empty), "field '" + field + "'");
        }

        Map<String, Object> started = restDay("PPL", 3);
        started.put("startedAt", "2026-12-13T08:00:00Z");
        assertRejected(user, restLogCreate(UUID.randomUUID(), started), "Unknown field 'startedAt'");
    }

    @Test
    @DisplayName("프로그램 이름이 비었거나 50 자를 넘거나, 위치가 음수면 거부한다")
    void rejectInvalidProgramSnapshot() {
        User user = newUser();
        assertRejected(user, restLogCreate(UUID.randomUUID(), restDay("   ", 3)), "Field 'programNameSnapshot'");
        assertRejected(user, restLogCreate(UUID.randomUUID(), restDay("a".repeat(51), 3)), "Field 'programNameSnapshot'");
        assertRejected(user, restLogCreate(UUID.randomUUID(), restDay("PPL", -1)), "Field 'itemPositionSnapshot'");
    }
}
