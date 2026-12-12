package com.liftcode.liftcode_server.sync.service.push.gymequipmentweightsetting;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.gym.domain.GymEquipmentWeightSetting;
import com.liftcode.liftcode_server.gym.domain.WeightMethod;
import com.liftcode.liftcode_server.gym.domain.WeightRange;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM_EQUIPMENT_WEIGHT_SETTING;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("장비 무게 설정 수정과 삭제 push")
class SyncPushGymEquipmentWeightSettingUpdateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("방식을 바꾸면 설정의 버전만 올리고 헬스장 버전은 그대로 두며 바뀐 필드만 기록한다")
    void switchActiveMethod() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = givenWeightSetting(user, gymId, "barbell", weightSettingValues(
                "BAR_AND_PLATES", "KG", 20.0, List.of(range(0, 20.0, 100.0, 2.5)), List.of(20.0, 10.0)));

        PushResponse response = push(user, weightSettingUpdate(settingId, 0, weightSettingValues(
                "RANGE", "KG", 20.0, List.of(range(0, 20.0, 100.0, 2.5)), List.of(10.0, 20.0))));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        GymEquipmentWeightSetting setting = findWeightSetting(settingId);
        assertThat(setting.getActiveWeightMethod()).isEqualTo(WeightMethod.RANGE);
        assertThat(setting.getVersion()).isEqualTo(1);
        assertThat(findGym(gymId).getVersion()).isEqualTo(0);
        assertThat(loggedChanges(response).get(0).values()).isEqualTo(Map.of("activeWeightMethod", "RANGE"));
    }

    @Test
    @DisplayName("구간 하나를 지우면 다른 구간은 위치를 그대로 두고, 구간만 바뀌어도 버전을 올린다")
    void removeOneRange() {
        User user = newUser();
        UUID gymId = givenGym(user, "Home", List.of("dumbbells"), List.of());
        UUID settingId = givenWeightSetting(user, gymId, "dumbbells", rangeValues(List.of(
                range(0, 2.0, 10.0, 1.0), range(1, 12.5, 30.0, 2.5), range(2, 32.0, 50.0, 2.0))));

        push(user, weightSettingUpdate(settingId, 0, rangeValues(List.of(
                range(0, 2.0, 10.0, 1.0), range(2, 32.0, 50.0, 2.0)))));
        flushAndClear();

        GymEquipmentWeightSetting setting = findWeightSetting(settingId);
        assertThat(setting.getRanges()).containsExactlyInAnyOrderEntriesOf(Map.of(
                0, new WeightRange(2.0, 10.0, 1.0),
                2, new WeightRange(32.0, 50.0, 2.0)));
        assertThat(setting.getVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("바뀐 값이 없으면 버전을 그대로 두고 값을 기록하지 않는다")
    void updateWithoutChange() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = givenWeightSetting(user, gymId, "barbell", weightSettingValues(
                "BAR_AND_PLATES", "KG", 20.0, List.of(range(0, 20.0, 100.0, 2.5)), List.of(20.0, 10.0)));

        PushResponse response = push(user, weightSettingUpdate(settingId, 0, weightSettingValues(
                "BAR_AND_PLATES", "KG", 20.0, List.of(range(0, 20.0, 100.0, 2.5)), List.of(10.0, 20.0))));
        flushAndClear();

        assertThat(findWeightSetting(settingId).getVersion()).isEqualTo(0);
        assertThat(loggedChanges(response).get(0).values()).isEmpty();
    }

    @Test
    @DisplayName("다른 기기가 먼저 바꿨으면 CONFLICT 로 응답한다")
    void conflictOnStaleBaseVersion() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));
        push(user, weightSettingUpdate(settingId, 0, barAndPlatesValues(15.0, List.of(20.0))));
        flushAndClear();

        PushResult result = push(user, weightSettingUpdate(settingId, 0,
                barAndPlatesValues(25.0, List.of(20.0)))).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(GYM_EQUIPMENT_WEIGHT_SETTING, settingId, 1));
    }

    @Test
    @DisplayName("초기화하면 설정을 지우고 DELETE 를 기록한다")
    void resetDeletesSetting() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));

        PushResponse response = push(user, weightSettingDelete(settingId, 0));
        flushAndClear();

        assertThat(gymEquipmentWeightSettingRepository.findById(settingId)).isEmpty();
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(GYM_EQUIPMENT_WEIGHT_SETTING, settingId, DELETE, 1, null));
    }

    @Test
    @DisplayName("초기화 후 다시 만든 설정에는 지운 설정을 보고 보낸 수정이 닿지 않는다")
    void staleUpdateDoesNotReachRecreatedSetting() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID firstId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));
        push(user, weightSettingDelete(firstId, 0));
        flushAndClear();
        UUID secondId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(15.0, List.of(10.0)));

        assertThatThrownBy(() -> push(user, weightSettingUpdate(firstId, 0,
                barAndPlatesValues(25.0, List.of(20.0)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Equipment weight setting not found");

        assertThat(findWeightSetting(secondId).getBarWeight()).isEqualTo(15.0);
    }
}
