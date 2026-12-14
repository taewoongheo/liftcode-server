package com.liftcode.liftcode_server.sync.service.push.gymequipmentweightsetting;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("장비 무게 설정 push 입력 검증")
class SyncPushGymEquipmentWeightSettingValidationTest extends SyncPushTestSupport {

    private User user;
    private UUID gymId;

    @BeforeEach
    void setUp() {
        user = newUser();
        gymId = givenGym(user);
    }

    private void assertRejected(String equipmentId, Map<String, Object> values, String message) {
        assertThatThrownBy(() -> push(user, weightSettingCreate(UUID.randomUUID(), gymId, equipmentId, values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining(message);
    }

    @Test
    @DisplayName("카탈로그에 없는 장비나 무게 설정이 없는 장비는 거부한다")
    void rejectEquipmentWithoutWeightSettings() {
        assertRejected("hoverboard", barAndPlatesValues(20.0, List.of(20.0)), "Equipment not in the catalog");
        assertRejected("flat_bench", barAndPlatesValues(20.0, List.of(20.0)), "Equipment has no weight settings");
    }

    @Test
    @DisplayName("쓰는 방식에 값이 없으면 거부한다")
    void rejectActiveMethodWithoutValues() {
        assertRejected("dumbbells", rangeValues(List.of()), "The active weight method has no values: RANGE");
        assertRejected("barbell", weightSettingValues("BAR_AND_PLATES", "KG", null,
                List.of(range(0, 2.0, 10.0, 1.0)), List.of()), "The active weight method has no values: BAR_AND_PLATES");
    }

    @Test
    @DisplayName("바 무게와 원판은 함께 보내야 한다")
    void rejectBarWithoutPlates() {
        assertRejected("barbell", weightSettingValues("RANGE", "KG", 20.0,
                List.of(range(0, 2.0, 10.0, 1.0)), List.of()), "A bar weight and at least one plate");
    }

    @Test
    @DisplayName("구간은 최소가 최대보다 크거나, 간격이 0.5 lb 보다 작거나, 500 kg 을 넘으면 거부한다")
    void rejectInvalidRange() {
        assertRejected("dumbbells", rangeValues(List.of(range(0, 10.0, 2.0, 1.0))), "invalid range at position 0");
        assertRejected("dumbbells", rangeValues(List.of(range(1, 2.0, 10.0, 0.1))), "invalid range at position 1");
        assertRejected("dumbbells", rangeValues(List.of(range(2, 2.0, 600.0, 1.0))), "invalid range at position 2");
    }

    @Test
    @DisplayName("파운드 단위 구간은 킬로그램으로 바꿔 검사한다")
    void checkRangeInKilograms() {
        assertRejected("dumbbells", weightSettingValues("RANGE", "LB", null,
                List.of(range(0, 5.0, 1200.0, 5.0)), List.of()), "invalid range at position 0");
    }

    @Test
    @DisplayName("구간이 고를 수 있는 무게가 5000 개를 넘으면 거부한다")
    void rejectTooManyWeights() {
        assertRejected("dumbbells", rangeValues(List.of(range(0, 0.0, 500.0, 0.25), range(1, 0.0, 500.0, 0.25),
                range(2, 0.0, 500.0, 0.25))), "offers more than 5000 weights");
    }

    @Test
    @DisplayName("구간 위치가 겹치거나 음수면 거부한다")
    void rejectInvalidPositions() {
        assertRejected("dumbbells", rangeValues(List.of(range(0, 2.0, 10.0, 1.0), range(0, 12.0, 20.0, 2.0))),
                "distinct integer positions");
        assertRejected("dumbbells", rangeValues(List.of(range(-1, 2.0, 10.0, 1.0))), "distinct integer positions");
    }

    @Test
    @DisplayName("구간 위치가 소수면 잘라 저장하지 않고 거부한다")
    void rejectFractionalPosition() {
        Map<String, Object> fractional = new HashMap<>(range(0, 2.0, 10.0, 1.0));
        fractional.put("position", 1.5);

        assertRejected("dumbbells", rangeValues(List.of(range(0, 12.0, 20.0, 2.0), fractional)),
                "distinct integer positions");
    }

    @Test
    @DisplayName("원판이 겹치거나 0.1 kg 보다 가벼우면 거부한다")
    void rejectInvalidPlates() {
        assertRejected("barbell", barAndPlatesValues(20.0, List.of(10.0, 10.0)),
                "Duplicate value in field 'plateDenominations'");
        assertRejected("barbell", barAndPlatesValues(20.0, List.of(0.05)), "Field 'plateDenominations'");
        assertRejected("barbell", weightSettingValues("BAR_AND_PLATES", "LB", 45.0, List.of(), List.of(0.2)),
                "Field 'plateDenominations'");
    }

    @Test
    @DisplayName("구간의 값이 빠지거나 방식 이름이 다르면 거부한다")
    void rejectMissingOrUnknownValues() {
        Map<String, Object> incompleteRange = new HashMap<>(range(0, 2.0, 10.0, 1.0));
        incompleteRange.remove("increment");
        assertRejected("dumbbells", rangeValues(List.of(incompleteRange)), "Missing or invalid value for field 'ranges'");

        Map<String, Object> lowercaseMethod = new HashMap<>(barAndPlatesValues(20.0, List.of(20.0)));
        lowercaseMethod.put("activeWeightMethod", "bar_and_plates");
        assertRejected("barbell", lowercaseMethod, "Missing or invalid value for field 'activeWeightMethod'");
    }

    @Test
    @DisplayName("수정도 같은 규칙으로 검사한다")
    void checkUpdate() {
        UUID settingId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));

        assertThatThrownBy(() -> push(user, weightSettingUpdate(settingId, 0,
                barAndPlatesValues(20.0, List.of(10.0, 10.0)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Duplicate value in field 'plateDenominations'");
    }
}
