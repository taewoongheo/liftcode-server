package com.liftcode.liftcode_server.sync.service.push.gymequipmentweightsetting;

import com.liftcode.liftcode_server.common.domain.WeightUnit;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.gym.domain.GymEquipmentWeightSetting;
import com.liftcode.liftcode_server.gym.domain.WeightMethod;
import com.liftcode.liftcode_server.gym.domain.WeightRange;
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

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM_EQUIPMENT_WEIGHT_SETTING;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("장비 무게 설정 생성 push")
class SyncPushGymEquipmentWeightSettingCreateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("바와 원판 설정을 만들면 버전 0 으로 저장하고 원판을 정렬해 기록한다")
    void createBarAndPlatesSetting() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = UUID.randomUUID();

        PushResponse response = push(user, weightSettingCreate(settingId, gymId, "barbell",
                barAndPlatesValues(20.0, List.of(20.0, 2.5, 10.0))));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        GymEquipmentWeightSetting setting = findWeightSetting(settingId);
        assertThat(setting.getGym().getId()).isEqualTo(gymId);
        assertThat(setting.getEquipmentId()).isEqualTo("barbell");
        assertThat(setting.getActiveWeightMethod()).isEqualTo(WeightMethod.BAR_AND_PLATES);
        assertThat(setting.getBarUnit()).isEqualTo(WeightUnit.KG);
        assertThat(setting.getBarWeight()).isEqualTo(20.0);
        assertThat(setting.getPlateDenominations()).containsExactlyInAnyOrder(2.5, 10.0, 20.0);
        assertThat(setting.getVersion()).isEqualTo(0);
        Map<String, Object> logged = loggedChanges(response).get(0).values();
        assertThat(logged).containsEntry("gymId", gymId.toString())
                .containsEntry("equipmentId", "barbell")
                .containsEntry("activeWeightMethod", "BAR_AND_PLATES")
                .containsEntry("plateDenominations", List.of(2.5, 10.0, 20.0));
    }

    @Test
    @DisplayName("구간 설정은 보낸 위치를 그대로 저장한다")
    void createRangeSettingWithPositions() {
        User user = newUser();
        UUID gymId = givenGym(user, "Home", List.of("dumbbells"), List.of());
        UUID settingId = UUID.randomUUID();

        push(user, weightSettingCreate(settingId, gymId, "dumbbells",
                rangeValues(List.of(range(3, 12.5, 30.0, 2.5), range(0, 2.0, 10.0, 1.0)))));
        flushAndClear();

        assertThat(findWeightSetting(settingId).getRanges()).containsExactlyInAnyOrderEntriesOf(Map.of(
                0, new WeightRange(2.0, 10.0, 1.0),
                3, new WeightRange(12.5, 30.0, 2.5)));
    }

    @Test
    @DisplayName("쓰지 않는 방식의 값도 함께 저장한다")
    void keepInactiveMethodValues() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = UUID.randomUUID();

        push(user, weightSettingCreate(settingId, gymId, "barbell", weightSettingValues(
                "RANGE", "KG", 20.0, List.of(range(0, 20.0, 100.0, 2.5)), List.of(20.0, 10.0))));
        flushAndClear();

        GymEquipmentWeightSetting setting = findWeightSetting(settingId);
        assertThat(setting.getActiveWeightMethod()).isEqualTo(WeightMethod.RANGE);
        assertThat(setting.getBarWeight()).isEqualTo(20.0);
        assertThat(setting.getPlateDenominations()).containsExactlyInAnyOrder(10.0, 20.0);
    }

    @Test
    @DisplayName("헬스장과 그 설정을 한 operation 으로 만들 수 있다")
    void createWithGymInOneOperation() {
        User user = newUser();
        UUID gymId = UUID.randomUUID();
        UUID settingId = UUID.randomUUID();

        PushResponse response = push(user,
                weightSettingCreate(settingId, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0))),
                gymCreate(gymId, gymValues("Home", List.of("barbell"), List.of())));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findWeightSetting(settingId).getGym().getId()).isEqualTo(gymId);
    }

    @Test
    @DisplayName("다른 기기가 같은 장비의 설정을 다른 ID 로 먼저 만들었으면 CONFLICT 로 응답하고 그 설정을 담는다")
    void conflictWhenAnotherDeviceCreatedSettingForEquipment() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID storedId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));
        UUID settingId = UUID.randomUUID();

        PushResult result = push(user, weightSettingCreate(settingId, gymId, "barbell",
                barAndPlatesValues(15.0, List.of(10.0)))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(GYM_EQUIPMENT_WEIGHT_SETTING, storedId, 0));
        assertThat(gymEquipmentWeightSettingRepository.findById(settingId)).isEmpty();
    }

    @Test
    @DisplayName("같은 ID 의 설정이 이미 있으면 CONFLICT 로 응답한다")
    void conflictWhenSettingIdExists() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));

        PushResult result = push(user, weightSettingCreate(settingId, gymId, "barbell",
                barAndPlatesValues(15.0, List.of(10.0)))).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(GYM_EQUIPMENT_WEIGHT_SETTING, settingId, 0));
    }

    @Test
    @DisplayName("초기화로 지운 설정은 새 ID 로 다시 만들 수 있다. 같은 operation 에서 지우고 만들어도 된다")
    void createAgainAfterReset() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID firstId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));
        UUID secondId = UUID.randomUUID();

        PushResponse response = push(user,
                weightSettingDelete(firstId, 0),
                weightSettingCreate(secondId, gymId, "barbell", barAndPlatesValues(15.0, List.of(10.0))));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(gymEquipmentWeightSettingRepository.findById(firstId)).isEmpty();
        assertThat(findWeightSetting(secondId).getBarWeight()).isEqualTo(15.0);
    }

    @Test
    @DisplayName("다시 만드는 설정을 초기화보다 먼저 보내도 지운 뒤에 만든다")
    void createBeforeResetInOperation() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID firstId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));
        UUID secondId = UUID.randomUUID();

        PushResponse response = push(user,
                weightSettingCreate(secondId, gymId, "barbell", barAndPlatesValues(15.0, List.of(10.0))),
                weightSettingDelete(firstId, 0));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(gymEquipmentWeightSettingRepository.findById(firstId)).isEmpty();
        assertThat(findWeightSetting(secondId).getBarWeight()).isEqualTo(15.0);
    }

    @Test
    @DisplayName("다른 헬스장의 같은 장비 설정과는 겹치지 않는다")
    void createSameEquipmentInAnotherGym() {
        User user = newUser();
        UUID homeId = givenGym(user);
        UUID officeId = givenGym(user, "Office", List.of("barbell"), List.of());
        givenWeightSetting(user, homeId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));
        UUID settingId = UUID.randomUUID();

        PushResponse response = push(user, weightSettingCreate(settingId, officeId, "barbell",
                barAndPlatesValues(15.0, List.of(10.0))));

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("헬스장에 없는 장비도 설정을 만들 수 있다")
    void createForEquipmentNotInGym() {
        User user = newUser();
        UUID gymId = givenGym(user, "Home", List.of(), List.of());

        PushResponse response = push(user, weightSettingCreate(UUID.randomUUID(), gymId, "barbell",
                barAndPlatesValues(20.0, List.of(20.0))));

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("한 operation 에서 같은 장비의 설정을 두 개 만들면 요청을 거부한다")
    void rejectTwoSettingsForEquipmentInOperation() {
        User user = newUser();
        UUID gymId = givenGym(user);

        assertThatThrownBy(() -> push(user,
                weightSettingCreate(UUID.randomUUID(), gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0))),
                weightSettingCreate(UUID.randomUUID(), gymId, "barbell", barAndPlatesValues(15.0, List.of(10.0)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("more than one weight setting for barbell");
    }

    @Test
    @DisplayName("없는 헬스장이나 다른 사용자의 헬스장에 만들면 요청을 거부한다")
    void rejectMissingOrOthersGym() {
        User user = newUser();
        UUID othersGymId = givenGym(newUser());

        assertThatThrownBy(() -> push(user, weightSettingCreate(UUID.randomUUID(), UUID.randomUUID(), "barbell",
                barAndPlatesValues(20.0, List.of(20.0)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Gym not found");
        assertThatThrownBy(() -> push(user, weightSettingCreate(UUID.randomUUID(), othersGymId, "barbell",
                barAndPlatesValues(20.0, List.of(20.0)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");
    }
}
