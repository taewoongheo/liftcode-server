package com.liftcode.liftcode_server.sync.service.push.setting;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.setting.domain.WorkoutSetting;
import com.liftcode.liftcode_server.setting.dto.WorkoutSettingState;
import com.liftcode.liftcode_server.setting.repository.WorkoutSettingRepository;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.pull.PullRequest;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SETTING;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("운동 설정 push")
class SyncPushWorkoutSettingTest extends SyncPushTestSupport {

    @Autowired
    private WorkoutSettingRepository settingRepository;

    @Test
    @DisplayName("설정을 만들면 버전 0 으로 저장하고 모든 값을 기록한다")
    void createSetting() {
        User user = newUser();
        UUID settingId = UUID.randomUUID();

        PushResponse response = push(user, settingCreate(settingId, false, true));
        flushAndClear();

        WorkoutSetting setting = settingRepository.findById(settingId).orElseThrow();
        assertThat(setting.isRirTrackingEnabled()).isFalse();
        assertThat(setting.isRestTimerEnabled()).isTrue();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WORKOUT_SETTING, settingId, CREATE, 0,
                Map.of("rirTrackingEnabled", false, "restTimerEnabled", true)));
    }

    @Test
    @DisplayName("다른 기기가 다른 ID 로 설정을 먼저 만들었으면 CONFLICT 로 응답한다")
    void conflictWhenAnotherDeviceCreatedSetting() {
        User user = newUser();
        UUID storedId = givenSetting(user);

        PushResult result = push(user, settingCreate(UUID.randomUUID(), true, true)).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_SETTING, storedId, 0));
    }

    @Test
    @DisplayName("설정을 고치면 바뀐 값만 기록한다")
    void updateSetting() {
        User user = newUser();
        UUID settingId = givenSetting(user);

        PushResponse response = push(user, new PushChange(WORKOUT_SETTING, settingId, UPDATE, 0,
                Map.of("rirTrackingEnabled", true, "restTimerEnabled", false)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(WORKOUT_SETTING, settingId, UPDATE, 1, Map.of("restTimerEnabled", false)));
    }

    @Test
    @DisplayName("설정을 지운다")
    void deleteSetting() {
        User user = newUser();
        UUID settingId = givenSetting(user);

        push(user, new PushChange(WORKOUT_SETTING, settingId, DELETE, 0, null));
        flushAndClear();

        assertThat(settingRepository.findById(settingId)).isEmpty();
    }

    @Test
    @DisplayName("값이 null 이면 false 로 읽지 않고 요청을 거부한다")
    void rejectNullValue() {
        User user = newUser();
        Map<String, Object> values = new HashMap<>();
        values.put("rirTrackingEnabled", null);
        values.put("restTimerEnabled", true);

        assertThatThrownBy(() -> push(user, new PushChange(WORKOUT_SETTING, UUID.randomUUID(), CREATE, null, values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("rirTrackingEnabled");
    }

    @Test
    @DisplayName("pull 은 설정의 모든 값을 돌려준다")
    void pullSettingState() {
        User user = newUser();
        UUID settingId = givenSetting(user);

        assertThat(syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L)).resources())
                .containsExactly(PullResource.existing(WORKOUT_SETTING, settingId, 0, new WorkoutSettingState(true, true)));
    }

    private UUID givenSetting(User user) {
        UUID settingId = UUID.randomUUID();
        push(user, settingCreate(settingId, true, true));
        flushAndClear();
        return settingId;
    }

    private static PushChange settingCreate(UUID settingId, boolean rirTrackingEnabled, boolean restTimerEnabled) {
        return new PushChange(WORKOUT_SETTING, settingId, CREATE, null,
                Map.of("rirTrackingEnabled", rirTrackingEnabled, "restTimerEnabled", restTimerEnabled));
    }
}
