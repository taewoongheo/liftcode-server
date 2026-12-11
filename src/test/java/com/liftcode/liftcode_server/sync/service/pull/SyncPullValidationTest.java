package com.liftcode.liftcode_server.sync.service.pull;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.service.SyncPullTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("pull 검증")
class SyncPullValidationTest extends SyncPullTestSupport {

    @Test
    @DisplayName("deviceId 가 없으면 요청을 거부한다")
    void rejectMissingDeviceId() {
        User user = newUser();

        assertThatThrownBy(() -> pull(user, null, 0L))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Device ID");
    }

    @Test
    @DisplayName("afterSequence 가 없으면 요청을 거부한다")
    void rejectMissingAfterSequence() {
        User user = newUser();

        assertThatThrownBy(() -> pull(user, UUID.randomUUID(), null))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("After sequence");
    }

    @Test
    @DisplayName("afterSequence 가 음수면 요청을 거부한다")
    void rejectNegativeAfterSequence() {
        User user = newUser();

        assertThatThrownBy(() -> pull(user, UUID.randomUUID(), -1L))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("After sequence");
    }

    @Test
    @DisplayName("커서가 사용자의 마지막 sequence 보다 뒤에 있으면 요청을 거부한다")
    void rejectCursorAheadOfLatest() {
        User user = newUser();
        long created = pushed(user, programCreate(programValues("ProgramA")));

        assertThatThrownBy(() -> pull(user, UUID.randomUUID(), created + 1))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("ahead of the change log");
    }

    @Test
    @DisplayName("다른 사용자의 sequence 를 커서로 보내면 요청을 거부한다")
    void rejectOtherUsersSequence() {
        User user = newUser();
        User other = newUser();
        long otherSequence = pushed(other, programCreate(programValues("Theirs")));

        assertThatThrownBy(() -> pull(user, UUID.randomUUID(), otherSequence))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("ahead of the change log");
    }

    @Test
    @DisplayName("같은 기기의 커서가 이전 pull 보다 뒤로 가면 요청을 거부한다")
    void rejectCursorMovingBackwards() {
        User user = newUser();
        UUID deviceId = UUID.randomUUID();
        long first = pushed(user, programCreate(programValues("ProgramA")));
        long second = pushed(user, programCreate(programValues("ProgramB")));
        pull(user, deviceId, second);

        assertThatThrownBy(() -> pull(user, deviceId, first))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("behind the device's last pull");

        assertThat(findDeviceState(user, deviceId).getLastPulledSequence()).isEqualTo(second);
    }

    @Test
    @DisplayName("커서는 기기마다 따로 기록되어, 다른 기기는 더 앞의 커서로 pull 할 수 있다")
    void keepCursorPerDevice() {
        User user = newUser();
        UUID laptop = UUID.randomUUID();
        UUID phone = UUID.randomUUID();
        long first = pushed(user, programCreate(programValues("ProgramA")));
        long second = pushed(user, programCreate(programValues("ProgramB")));
        pull(user, laptop, second);

        pull(user, phone, first);

        assertThat(findDeviceState(user, laptop).getLastPulledSequence()).isEqualTo(second);
        assertThat(findDeviceState(user, phone).getLastPulledSequence()).isEqualTo(first);
    }
}
