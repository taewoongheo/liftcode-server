package com.liftcode.liftcode_server.sync.service.push.program;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Program 수정 push")
class SyncPushProgramUpdateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("반영되면 APPLIED 결과에 다음 버전(1)을 담아 응답한다")
    void returnAppliedResultWithNextVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        PushResponse response = push(user, programUpdate(programId, 0, programValues("Renamed")));

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.sequence()).isNotNull();
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM, programId, 1));
    }

    @Test
    @DisplayName("보낸 값으로 모든 필드를 바꾼다")
    void replaceAllFields() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        push(user, programUpdate(programId, 0, programValues("Renamed")));
        flushAndClear();

        Program program = findProgram(programId);
        assertThat(program.getName()).isEqualTo("Renamed");
        assertThat(program.getProgressStartedAt()).isEqualTo(Instant.parse(STARTED_AT));
        assertThat(program.getVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("name 을 그대로 보내고 progressStartedAt 만 바꾸면 name 은 유지된다")
    void updateProgressStartedAt() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        push(user, programUpdate(programId, 0, Map.of("name", "Original", "progressStartedAt", "2026-12-01T09:00:00Z")));
        flushAndClear();

        Program program = findProgram(programId);
        assertThat(program.getProgressStartedAt()).isEqualTo(Instant.parse("2026-12-01T09:00:00Z"));
        assertThat(program.getName()).isEqualTo("Original");
    }

    @Test
    @DisplayName("progressStartedAt 은 DB 처럼 마이크로초까지만 저장하고 기록해, 같은 시각을 다시 보내면 버전이 그대로다")
    void cutProgressStartedAtToMicroseconds() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");
        Map<String, Object> values = Map.of("name", "Original", "progressStartedAt", "2026-12-01T09:00:00.123456789Z");

        PushResponse changed = push(user, programUpdate(programId, 0, values));
        flushAndClear();
        PushResponse resent = push(user, programUpdate(programId, 1, values));
        flushAndClear();

        Program program = findProgram(programId);
        assertThat(program.getProgressStartedAt()).isEqualTo(Instant.parse("2026-12-01T09:00:00.123456Z"));
        assertThat(program.getVersion()).isEqualTo(1);
        assertThat(loggedChanges(changed)).containsExactly(new SyncChange(PROGRAM, programId, UPDATE, 1,
                Map.of("progressStartedAt", "2026-12-01T09:00:00.123456Z")));
        assertThat(loggedChanges(resent)).containsExactly(new SyncChange(PROGRAM, programId, UPDATE, 1, Map.of()));
    }

    @Test
    @DisplayName("앞뒤 공백을 빼고 50자인 이름은 앞뒤 공백 없이 저장한다")
    void acceptNameOfMaxLengthWithSurroundingSpaces() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");
        String name = " " + "a".repeat(50) + " ";

        PushResponse response = push(user, programUpdate(programId, 0, programValues(name)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findProgram(programId).getName()).isEqualTo("a".repeat(50));
    }

    @Test
    @DisplayName("ChangeLog 에는 수정 후 버전과 실제로 바뀐 필드만 저장된다")
    void recordUpdateInChangeLog() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        PushResponse response = push(user, programUpdate(programId, 0, programValues("Renamed")));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(PROGRAM, programId, UPDATE, 1, Map.of("name", "Renamed")));
    }

    @Test
    @DisplayName("연속으로 수정하면 버전이 1 씩 오른다")
    void incrementVersionOnEachUpdate() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        push(user, programUpdate(programId, 0, programValues("First")));
        flushAndClear();
        PushResponse second = push(user, programUpdate(programId, 1, programValues("Second")));
        flushAndClear();

        assertThat(second.results().get(0).resources()).containsExactly(new ResourceVersion(PROGRAM, programId, 2));
        Program program = findProgram(programId);
        assertThat(program.getName()).isEqualTo("Second");
        assertThat(program.getVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("baseVersion 이 현재 버전과 다르면 CONFLICT 로 응답하고 현재 버전을 돌려주며 행은 바뀌지 않는다")
    void conflictWhenBaseVersionIsStale() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");
        push(user, programUpdate(programId, 0, programValues("First")));
        flushAndClear();

        PushResponse response = push(user, programUpdate(programId, 0, programValues("Stale")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.sequence()).isNull();
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM, programId, 1));
        Program program = findProgram(programId);
        assertThat(program.getName()).isEqualTo("First");
        assertThat(program.getVersion()).isEqualTo(1);
        assertThat(changeLogCount(user)).isEqualTo(2);
    }

    @Test
    @DisplayName("다른 사용자의 리소스를 수정하면 요청을 거부하고 그 행은 바뀌지 않는다")
    void rejectUpdatingResourceOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID programId = givenProgram(owner, "Owner's");

        assertThatThrownBy(() -> push(other, programUpdate(programId, 0, programValues("Taken"))))
                .isInstanceOf(InvalidRequestException.class);

        Program program = findProgram(programId);
        assertThat(program.getName()).isEqualTo("Owner's");
        assertThat(program.getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("숫자로 보낸 name 은 문자열로 기록한다")
    void recordNumericNameAsString() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        PushResponse response = push(user, programUpdate(programId, 0, Map.of("name", 123, "progressStartedAt", STARTED_AT)));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(PROGRAM, programId, UPDATE, 1, Map.of("name", "123")));
    }
}
