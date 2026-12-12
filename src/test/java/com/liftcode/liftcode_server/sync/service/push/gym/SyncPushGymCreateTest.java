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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("헬스장 생성 push")
class SyncPushGymCreateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("헬스장을 만들면 버전 0 으로 저장하고 ID 를 정렬해 모든 값을 기록한다")
    void createGym() {
        User user = newUser();
        UUID gymId = UUID.randomUUID();

        PushResponse response = push(user, gymCreate(gymId,
                gymValues("  Home  ", List.of("dumbbells", "barbell"), List.of("deadlift_barbell", "barbell_bench_press"))));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        Gym gym = findGym(gymId);
        assertThat(gym.getName()).isEqualTo("Home");
        assertThat(gym.getEquipmentIds()).containsExactlyInAnyOrder("barbell", "dumbbells");
        assertThat(gym.getExerciseIds()).containsExactlyInAnyOrder("barbell_bench_press", "deadlift_barbell");
        assertThat(gym.getVersion()).isEqualTo(0);
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(GYM, gymId, CREATE, 0, Map.of(
                "name", "Home",
                "equipmentIds", List.of("barbell", "dumbbells"),
                "exerciseIds", List.of("barbell_bench_press", "deadlift_barbell"))));
    }

    @Test
    @DisplayName("장비와 운동이 없는 헬스장도 만들 수 있다")
    void createEmptyGym() {
        User user = newUser();
        UUID gymId = UUID.randomUUID();

        PushResponse response = push(user, gymCreate(gymId, gymValues("Hotel", List.of(), List.of())));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findGym(gymId).getEquipmentIds()).isEmpty();
    }

    @Test
    @DisplayName("같은 ID 의 헬스장이 이미 있으면 CONFLICT 로 응답하고 그 헬스장을 담는다")
    void conflictWhenGymIdExists() {
        User user = newUser();
        UUID gymId = givenGym(user);

        PushResult result = push(user, gymCreate(gymId, gymValues("Office", List.of(), List.of()))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(GYM, gymId, 0));
        assertThat(findGym(gymId).getName()).isEqualTo("Home");
    }

    @Test
    @DisplayName("다른 사용자의 헬스장 ID 로 만들면 요청을 거부한다")
    void rejectIdOfAnotherUsersGym() {
        UUID gymId = givenGym(newUser());
        User user = newUser();

        assertThatThrownBy(() -> push(user, gymCreate(gymId, gymValues("Office", List.of(), List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");
    }

    @Test
    @DisplayName("이름이 비었거나 공백을 빼고 20 자를 넘으면 요청을 거부한다")
    void rejectInvalidName() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, gymCreate(UUID.randomUUID(), gymValues("   ", List.of(), List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Field 'name'");
        assertThatThrownBy(() -> push(user, gymCreate(UUID.randomUUID(),
                gymValues("a".repeat(Gym.MAX_NAME_LENGTH + 1), List.of(), List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Field 'name'");
    }

    @Test
    @DisplayName("카탈로그에 없는 장비나 운동이 있으면 요청을 거부한다")
    void rejectIdsNotInCatalog() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, gymCreate(UUID.randomUUID(),
                gymValues("Home", List.of("hoverboard"), List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Equipment not in the catalog: hoverboard");
        assertThatThrownBy(() -> push(user, gymCreate(UUID.randomUUID(),
                gymValues("Home", List.of(), List.of("not_an_exercise")))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Exercise not in the catalog: not_an_exercise");
    }

    @Test
    @DisplayName("같은 장비나 운동을 두 번 보내면 요청을 거부한다")
    void rejectDuplicateIds() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, gymCreate(UUID.randomUUID(),
                gymValues("Home", List.of("barbell", "barbell"), List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Duplicate value in field 'equipmentIds': barbell");
    }

    @Test
    @DisplayName("필드가 빠지면 요청을 거부한다")
    void rejectMissingField() {
        User user = newUser();
        Map<String, Object> values = new HashMap<>(gymValues("Home", List.of(), List.of()));
        values.remove("exerciseIds");

        assertThatThrownBy(() -> push(user, gymCreate(UUID.randomUUID(), values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Missing or invalid value for field 'exerciseIds'");
    }
}
