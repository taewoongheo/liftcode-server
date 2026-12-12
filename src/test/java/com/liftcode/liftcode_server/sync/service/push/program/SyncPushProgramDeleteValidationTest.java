package com.liftcode.liftcode_server.sync.service.push.program;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Program 삭제 push 검증")
class SyncPushProgramDeleteValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("baseVersion 이 없으면 요청을 거부한다")
    void rejectMissingBaseVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        PushChange delete = new PushChange(PROGRAM, programId, DELETE, null, null);

        assertThatThrownBy(() -> push(user, delete))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("base version");

        assertThat(programRepository.findById(programId)).isPresent();
    }

    @Test
    @DisplayName("values 가 있으면 요청을 거부한다")
    void rejectValues() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        PushChange delete = new PushChange(PROGRAM, programId, DELETE, 0, Map.of("name", "ProgramA"));

        assertThatThrownBy(() -> push(user, delete))
                .isInstanceOf(InvalidRequestException.class);

        assertThat(programRepository.findById(programId)).isPresent();
        assertThat(changeLogCount(user)).isEqualTo(1);
    }

    @Test
    @DisplayName("없는 Program 을 지우면 요청을 거부한다")
    void rejectMissingProgram() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, programDelete(UUID.randomUUID(), 0)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Program not found");

        assertThat(changeLogCount(user)).isZero();
    }
}
