package com.liftcode.liftcode_server.sync.service.push.program;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Program 생성 push 입력 검증")
class SyncPushProgramCreateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("values 에 명세에 없는 키가 있으면 요청을 거부한다")
    void rejectUnknownKey() {
        User user = newUser();
        PushChange change = programCreate(Map.of("name", "ProgramA", "progressStartedAt", STARTED_AT, "nmae", "typo"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("nmae");
    }

    @Test
    @DisplayName("values 의 타입이 틀리면 요청을 거부한다")
    void rejectInvalidType() {
        User user = newUser();
        PushChange change = programCreate(Map.of("name", "ProgramA", "progressStartedAt", "not-a-date"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("name 이 없으면 요청을 거부한다")
    void rejectMissingName() {
        User user = newUser();
        PushChange change = programCreate(Map.of("progressStartedAt", STARTED_AT));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("name 을 null 로 보내면 요청을 거부한다")
    void rejectNullName() {
        User user = newUser();
        Map<String, Object> values = new HashMap<>();
        values.put("name", null);
        values.put("progressStartedAt", STARTED_AT);

        assertThatThrownBy(() -> push(user, programCreate(values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("name 이 빈 문자열이면 요청을 거부한다")
    void rejectBlankName() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, programCreate(programValues(""))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("name 이 50자를 넘으면 요청을 거부한다")
    void rejectTooLongName() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, programCreate(programValues("a".repeat(51)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("progressStartedAt 이 없으면 요청을 거부한다")
    void rejectMissingProgressStartedAt() {
        User user = newUser();
        PushChange change = programCreate(Map.of("name", "ProgramA"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("progressStartedAt");
    }

    @Test
    @DisplayName("values 가 없으면 요청을 거부한다")
    void rejectMissingValues() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, programCreate(null)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Missing field 'values'");
    }

    @Test
    @DisplayName("baseVersion 이 있으면 요청을 거부한다")
    void rejectBaseVersion() {
        User user = newUser();
        PushChange change = new PushChange(PROGRAM, UUID.randomUUID(), CREATE, 0, programValues("ProgramA"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class);
    }
}
