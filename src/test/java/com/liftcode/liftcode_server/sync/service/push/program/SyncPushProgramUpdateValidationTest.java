package com.liftcode.liftcode_server.sync.service.push.program;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Program 수정 push 입력 검증")
class SyncPushProgramUpdateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("name 을 null 로 보내면 요청을 거부하고 행은 바뀌지 않는다")
    void rejectNullName() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");
        Map<String, Object> values = new HashMap<>();
        values.put("name", null);
        values.put("progressStartedAt", STARTED_AT);

        assertThatThrownBy(() -> push(user, programUpdate(programId, 0, values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");

        Program program = findProgram(programId);
        assertThat(program.getName()).isEqualTo("Original");
        assertThat(program.getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("progressStartedAt 을 null 로 보내면 요청을 거부한다")
    void rejectNullProgressStartedAt() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");
        Map<String, Object> values = new HashMap<>();
        values.put("name", "Original");
        values.put("progressStartedAt", null);

        assertThatThrownBy(() -> push(user, programUpdate(programId, 0, values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("progressStartedAt");
    }

    @Test
    @DisplayName("progressStartedAt 을 빈 문자열로 보내면 무시하지 않고 요청을 거부한다")
    void rejectBlankProgressStartedAt() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        assertThatThrownBy(() -> push(user, programUpdate(programId, 0, Map.of("name", "Original", "progressStartedAt", ""))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("progressStartedAt");

        assertThat(changeLogCount(user)).isEqualTo(1);
    }

    @Test
    @DisplayName("name 이 공백뿐이면 요청을 거부한다")
    void rejectBlankName() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        assertThatThrownBy(() -> push(user, programUpdate(programId, 0, programValues("   "))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("name 이 50자를 넘으면 요청을 거부한다")
    void rejectTooLongName() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        assertThatThrownBy(() -> push(user, programUpdate(programId, 0, programValues("a".repeat(51)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("values 가 비어 있으면 빠진 필드가 있어 요청을 거부한다")
    void rejectEmptyValues() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        assertThatThrownBy(() -> push(user, programUpdate(programId, 0, Map.of())))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Missing or invalid value for field 'name'");

        assertThat(changeLogCount(user)).isEqualTo(1);
    }

    @Test
    @DisplayName("바뀐 필드만 보내면 나머지 필드가 빠져서 요청을 거부한다")
    void rejectChangedFieldsOnly() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        assertThatThrownBy(() -> push(user, programUpdate(programId, 0, Map.of("name", "Renamed"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Missing or invalid value for field 'progressStartedAt'");
    }

    @Test
    @DisplayName("values 가 없으면 요청을 거부한다")
    void rejectMissingValues() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        assertThatThrownBy(() -> push(user, programUpdate(programId, 0, null)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Missing field 'values'");
    }

    @Test
    @DisplayName("values 에 명세에 없는 키가 있으면 요청을 거부한다")
    void rejectUnknownKey() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");

        assertThatThrownBy(() -> push(user, programUpdate(programId, 0, Map.of("nmae", "typo"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("nmae");
    }

    @Test
    @DisplayName("baseVersion 이 없으면 요청을 거부한다")
    void rejectMissingBaseVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "Original");
        PushChange change = new PushChange(PROGRAM, programId, UPDATE, null, Map.of("name", "Renamed"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("없는 Program 을 수정하면 요청을 거부한다")
    void rejectMissingProgram() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, programUpdate(UUID.randomUUID(), 0, programValues("Renamed"))))
                .isInstanceOf(InvalidRequestException.class);

        assertThat(changeLogCount(user)).isZero();
    }
}
