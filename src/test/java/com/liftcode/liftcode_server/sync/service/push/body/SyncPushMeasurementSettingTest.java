package com.liftcode.liftcode_server.sync.service.push.body;

import com.liftcode.liftcode_server.body.domain.MeasurementSetting.DistanceUnit;
import com.liftcode.liftcode_server.body.repository.MeasurementSettingRepository;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.MEASUREMENT_SETTING;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("측정 단위 설정 push")
class SyncPushMeasurementSettingTest extends SyncPushTestSupport {

    @Autowired
    private MeasurementSettingRepository settingRepository;

    @Test
    @DisplayName("설정을 만들고 고치고 지운다")
    void createUpdateAndDeleteSetting() {
        User user = newUser();
        UUID settingId = UUID.randomUUID();

        PushResponse created = push(user, new PushChange(MEASUREMENT_SETTING, settingId, CREATE, null,
                Map.of("distanceUnit", "MI")));
        flushAndClear();
        assertThat(loggedChanges(created)).containsExactly(
                new SyncChange(MEASUREMENT_SETTING, settingId, CREATE, 0, Map.of("distanceUnit", "MI")));

        push(user, new PushChange(MEASUREMENT_SETTING, settingId, UPDATE, 0, Map.of("distanceUnit", "KM")));
        flushAndClear();
        assertThat(settingRepository.findById(settingId).orElseThrow().getDistanceUnit()).isEqualTo(DistanceUnit.KM);

        push(user, new PushChange(MEASUREMENT_SETTING, settingId, DELETE, 1, null));
        flushAndClear();
        assertThat(settingRepository.findById(settingId)).isEmpty();
    }

    @Test
    @DisplayName("다른 기기가 다른 ID 로 설정을 먼저 만들었으면 CONFLICT 로 응답한다")
    void conflictWhenAnotherDeviceCreatedSetting() {
        User user = newUser();
        UUID storedId = UUID.randomUUID();
        push(user, new PushChange(MEASUREMENT_SETTING, storedId, CREATE, null, Map.of("distanceUnit", "MI")));
        flushAndClear();

        PushResult result = push(user, new PushChange(MEASUREMENT_SETTING, UUID.randomUUID(), CREATE, null,
                Map.of("distanceUnit", "KM"))).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(MEASUREMENT_SETTING, storedId, 0));
    }

    @Test
    @DisplayName("같은 값으로 고치면 버전을 올리지 않고 값을 기록하지 않는다")
    void updateWithSameValue() {
        User user = newUser();
        UUID settingId = UUID.randomUUID();
        push(user, new PushChange(MEASUREMENT_SETTING, settingId, CREATE, null, Map.of("distanceUnit", "MI")));
        flushAndClear();

        PushResponse response = push(user, new PushChange(MEASUREMENT_SETTING, settingId, UPDATE, 0,
                Map.of("distanceUnit", "MI")));

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(MEASUREMENT_SETTING, settingId, UPDATE, 0, Map.of()));
    }

    @Test
    @DisplayName("알 수 없는 단위는 요청을 거부한다")
    void rejectUnknownUnit() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, new PushChange(MEASUREMENT_SETTING, UUID.randomUUID(), CREATE, null,
                Map.of("distanceUnit", "mi"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("distanceUnit");
    }
}
