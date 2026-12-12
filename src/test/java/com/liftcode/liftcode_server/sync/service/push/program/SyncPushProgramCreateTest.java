package com.liftcode.liftcode_server.sync.service.push.program;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushRequest;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Program 생성 push")
class SyncPushProgramCreateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("Program 과 ChangeLog 가 저장된다")
    void saveProgramsAndChangeLog() {
        User user = newUser();

        push(user, programCreate(programValues("ProgramA")), programCreate(programValues("ProgramB")));

        assertThat(programCount(user)).isEqualTo(2);
        assertThat(changeLogCount(user)).isEqualTo(1);
    }

    @Test
    @DisplayName("반영되면 APPLIED 결과에 sequence 와 각 리소스의 첫 버전(0)을 담아 응답한다")
    void returnAppliedResultWithFirstVersion() {
        User user = newUser();
        PushChange programA = programCreate(programValues("ProgramA"));
        PushChange programB = programCreate(programValues("ProgramB"));
        PushRequest request = pushRequest(programA, programB);

        PushResponse response = syncService.push(user.getId(), request);

        assertThat(response.results()).hasSize(1);
        PushResult result = response.results().get(0);
        assertThat(result.operationId()).isEqualTo(request.operations().get(0).operationId());
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.sequence()).isNotNull();
        assertThat(result.resources()).containsExactly(
                new ResourceVersion(PROGRAM, programA.resourceId(), 0),
                new ResourceVersion(PROGRAM, programB.resourceId(), 0));
    }

    @Test
    @DisplayName("ChangeLog 에는 반영 후 버전과 반영한 values 가 저장된다")
    void recordCreatesInChangeLog() {
        User user = newUser();
        PushChange programA = programCreate(programValues("ProgramA"));
        PushChange programB = programCreate(programValues("ProgramB"));

        PushResponse response = push(user, programA, programB);
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(PROGRAM, programA.resourceId(), CREATE, 0, programA.values()),
                new SyncChange(PROGRAM, programB.resourceId(), CREATE, 0, programB.values()));
    }

    @Test
    @DisplayName("이미 있는 내 리소스 ID 로 생성하면 CONFLICT 로 응답하고 기존 행은 바뀌지 않는다")
    void conflictWhenCreatingExistingResource() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        PushResponse response = push(user, programCreate(programId, programValues("Duplicate")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.sequence()).isNull();
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM, programId, 0));
        assertThat(findProgram(programId).getName()).isEqualTo("Original");
        assertThat(changeLogCount(user)).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 사용자의 리소스 ID 로 생성하면 요청을 거부하고 그 행은 바뀌지 않는다")
    void rejectCreatingResourceOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID programId = givenProgram(owner, "Owner's");

        assertThatThrownBy(() -> push(other, programCreate(programId, programValues("Taken"))))
                .isInstanceOf(InvalidRequestException.class);

        Program program = findProgram(programId);
        assertThat(program.getUser().getId()).isEqualTo(owner.getId());
        assertThat(program.getName()).isEqualTo("Owner's");
    }

    @Test
    @DisplayName("숫자로 보낸 name 은 문자열로 기록한다")
    void recordNumericNameAsString() {
        User user = newUser();
        UUID programId = UUID.randomUUID();

        PushResponse response = push(user,
                programCreate(programId, Map.of("name", 123, "progressStartedAt", STARTED_AT)));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(new SyncChange(PROGRAM, programId, CREATE, 0,
                Map.of("name", "123", "progressStartedAt", STARTED_AT)));
    }

    @Test
    @DisplayName("오프셋을 붙여 보낸 progressStartedAt 은 저장되는 UTC 시각으로 기록한다")
    void recordProgressStartedAtInUtc() {
        User user = newUser();
        UUID programId = UUID.randomUUID();

        PushResponse response = push(user,
                programCreate(programId, Map.of("name", "ProgramA", "progressStartedAt", "2026-11-26T18:00:00+09:00")));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(new SyncChange(PROGRAM, programId, CREATE, 0,
                Map.of("name", "ProgramA", "progressStartedAt", STARTED_AT)));
    }
}
