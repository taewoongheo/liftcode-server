package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.PushChange;
import com.liftcode.liftcode_server.sync.dto.PushRequest;
import com.liftcode.liftcode_server.sync.dto.PushResponse;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("push operation 처리")
class SyncPushOperationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("같은 operation 을 다시 보내면 다시 반영하지 않고 처음과 같은 결과를 돌려준다")
    void applyRetriedOperationOnce() {
        User user = newUser();
        PushRequest request = pushRequest(programCreate(programValues("ProgramA")));

        PushResponse first = syncService.push(user.getId(), request);
        flushAndClear();
        PushResponse retry = syncService.push(user.getId(), request);
        flushAndClear();

        assertThat(retry.results()).isEqualTo(first.results());
        assertThat(changeLogCount(user)).isEqualTo(1);
    }

    @Test
    @DisplayName("지원하지 않는 변경이 섞여 있으면 요청을 거부하고 아무것도 반영하지 않는다")
    void rejectOperationWithUnsupportedChange() {
        User user = newUser();
        PushChange program = programCreate(programValues("ProgramA"));
        PushChange workout = new PushChange(WORKOUT, UUID.randomUUID(), CREATE, null, Map.of("name", "WorkoutA"));

        assertThatThrownBy(() -> push(user, program, workout))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("WORKOUT");

        assertThat(programRepository.findById(program.resourceId())).isEmpty();
        assertThat(changeLogCount(user)).isZero();
    }

    @Test
    @DisplayName("지원하지 않는 변경 종류만 있어도 APPLIED 로 응답하지 않고 거부한다")
    void rejectUnsupportedChangeKind() {
        User user = newUser();
        PushChange delete = new PushChange(PROGRAM, UUID.randomUUID(), DELETE, 0, null);

        assertThatThrownBy(() -> push(user, delete))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("DELETE");

        assertThat(changeLogCount(user)).isZero();
    }

    @Test
    @DisplayName("한 operation 에서 같은 리소스를 두 번 바꾸면 요청을 거부하고 아무것도 반영하지 않는다")
    void rejectDuplicateResource() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");
        PushChange first = programUpdate(programId, 0, Map.of("name", "First"));
        PushChange second = programUpdate(programId, 0, Map.of("name", "Second"));

        assertThatThrownBy(() -> push(user, first, second))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Duplicate resource");

        assertThat(findProgram(programId).getName()).isEqualTo("Original");
        assertThat(changeLogCount(user)).isEqualTo(1);
    }

    @Test
    @DisplayName("변경 종류가 없으면 요청을 거부한다")
    void rejectChangeWithoutKind() {
        User user = newUser();
        PushChange change = new PushChange(PROGRAM, UUID.randomUUID(), null, null, programValues("ProgramA"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unsupported change");

        assertThat(changeLogCount(user)).isZero();
    }
}
