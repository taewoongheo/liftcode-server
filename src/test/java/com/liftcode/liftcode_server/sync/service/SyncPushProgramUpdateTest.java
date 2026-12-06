package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.PushResponse;
import com.liftcode.liftcode_server.sync.dto.PushResult;
import com.liftcode.liftcode_server.sync.dto.ResourceVersion;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.dto.PushStatus.APPLIED;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Program 수정 push")
class SyncPushProgramUpdateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("반영되면 APPLIED 결과에 다음 버전(1)을 담아 응답한다")
    void returnAppliedResultWithNextVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        PushResponse response = push(user, programUpdate(programId, 0, Map.of("name", "Renamed")));

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.sequence()).isNotNull();
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM, programId, 1));
    }

    @Test
    @DisplayName("보낸 필드만 바꾸고 나머지 필드는 유지한다")
    void updateOnlySentFields() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        push(user, programUpdate(programId, 0, Map.of("name", "Renamed")));
        flushAndClear();

        Program program = findProgram(programId);
        assertThat(program.getName()).isEqualTo("Renamed");
        assertThat(program.getProgressStartedAt()).isEqualTo(Instant.parse(STARTED_AT));
        assertThat(program.getVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("progressStartedAt 만 보내면 그 필드만 바꾸고 name 은 유지한다")
    void updateProgressStartedAt() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        push(user, programUpdate(programId, 0, Map.of("progressStartedAt", "2026-12-01T09:00:00Z")));
        flushAndClear();

        Program program = findProgram(programId);
        assertThat(program.getProgressStartedAt()).isEqualTo(Instant.parse("2026-12-01T09:00:00Z"));
        assertThat(program.getName()).isEqualTo("Original");
    }

    @Test
    @DisplayName("ChangeLog 에는 수정 후 버전과 클라이언트가 보낸 필드만 저장된다")
    void recordUpdateInChangeLog() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        PushResponse response = push(user, programUpdate(programId, 0, Map.of("name", "Renamed")));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(PROGRAM, programId, UPDATE, 1, Map.of("name", "Renamed")));
    }

    @Test
    @DisplayName("연속으로 수정하면 버전이 1 씩 오른다")
    void incrementVersionOnEachUpdate() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        push(user, programUpdate(programId, 0, Map.of("name", "First")));
        flushAndClear();
        PushResponse second = push(user, programUpdate(programId, 1, Map.of("name", "Second")));
        flushAndClear();

        assertThat(second.results().get(0).resources()).containsExactly(new ResourceVersion(PROGRAM, programId, 2));
        Program program = findProgram(programId);
        assertThat(program.getName()).isEqualTo("Second");
        assertThat(program.getVersion()).isEqualTo(2);
    }
}
