package com.liftcode.liftcode_server.sync.service.push.gym;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.gym.domain.Gym;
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

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("헬스장 수정 push")
class SyncPushGymUpdateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("운동 목록만 바꿔도 버전을 올리고 바뀐 필드만 기록한다")
    void updateExerciseIds() {
        User user = newUser();
        UUID gymId = givenGym(user, "Home", List.of("barbell"), List.of("barbell_bench_press", "barbell_back_squat"));

        PushResponse response = push(user, gymUpdate(gymId, 0,
                gymValues("Home", List.of("barbell"), List.of("deadlift_barbell", "barbell_back_squat"))));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        Gym gym = findGym(gymId);
        assertThat(gym.getExerciseIds()).containsExactlyInAnyOrder("barbell_back_squat", "deadlift_barbell");
        assertThat(gym.getVersion()).isEqualTo(1);
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(GYM, gymId, UPDATE, 1,
                Map.of("exerciseIds", List.of("barbell_back_squat", "deadlift_barbell"))));
    }

    @Test
    @DisplayName("이름과 장비를 바꾸면 버전을 올리고 바뀐 필드만 기록한다")
    void updateNameAndEquipment() {
        User user = newUser();
        UUID gymId = givenGym(user);

        PushResponse response = push(user, gymUpdate(gymId, 0,
                gymValues("Office", List.of("dumbbells"), List.of("barbell_bench_press"))));
        flushAndClear();

        Gym gym = findGym(gymId);
        assertThat(gym.getName()).isEqualTo("Office");
        assertThat(gym.getEquipmentIds()).containsExactly("dumbbells");
        assertThat(gym.getVersion()).isEqualTo(1);
        assertThat(loggedChanges(response).get(0).values())
                .isEqualTo(Map.of("name", "Office", "equipmentIds", List.of("dumbbells")));
    }

    @Test
    @DisplayName("바뀐 값이 없으면 버전을 그대로 두고 값을 기록하지 않는다")
    void updateWithoutChange() {
        User user = newUser();
        UUID gymId = givenGym(user, "Home", List.of("dumbbells", "barbell"), List.of("barbell_bench_press"));

        PushResponse response = push(user, gymUpdate(gymId, 0,
                gymValues("Home", List.of("barbell", "dumbbells"), List.of("barbell_bench_press"))));
        flushAndClear();

        assertThat(response.results().get(0).resources()).containsExactly(new ResourceVersion(GYM, gymId, 0));
        assertThat(findGym(gymId).getVersion()).isEqualTo(0);
        assertThat(loggedChanges(response).get(0).values()).isEmpty();
    }

    @Test
    @DisplayName("장비를 빼도 그 장비의 무게 설정은 남는다")
    void keepWeightSettingWhenEquipmentRemoved() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0, 10.0)));

        push(user, gymUpdate(gymId, 0, gymValues("Home", List.of(), List.of("barbell_bench_press"))));
        flushAndClear();

        assertThat(findGym(gymId).getEquipmentIds()).isEmpty();
        assertThat(findWeightSetting(settingId).getEquipmentId()).isEqualTo("barbell");
    }

    @Test
    @DisplayName("다른 기기가 먼저 바꿨으면 CONFLICT 로 응답하고 아무것도 바꾸지 않는다")
    void conflictOnStaleBaseVersion() {
        User user = newUser();
        UUID gymId = givenGym(user);
        push(user, gymUpdate(gymId, 0, gymValues("Office", List.of("barbell"), List.of("barbell_bench_press"))));
        flushAndClear();

        PushResult result = push(user, gymUpdate(gymId, 0,
                gymValues("Garage", List.of("barbell"), List.of("barbell_bench_press")))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(GYM, gymId, 1));
        assertThat(findGym(gymId).getName()).isEqualTo("Office");
    }

    @Test
    @DisplayName("없는 헬스장이나 다른 사용자의 헬스장을 바꾸면 요청을 거부한다")
    void rejectMissingOrOthersGym() {
        User user = newUser();
        UUID othersGymId = givenGym(newUser());

        assertThatThrownBy(() -> push(user, gymUpdate(UUID.randomUUID(), 0, gymValues("Home", List.of(), List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Gym not found");
        assertThatThrownBy(() -> push(user, gymUpdate(othersGymId, 0, gymValues("Home", List.of(), List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");
    }
}
