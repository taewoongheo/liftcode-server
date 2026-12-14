package com.liftcode.liftcode_server.sync.service.push.setting;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.setting.domain.RestTimerCategory;
import com.liftcode.liftcode_server.setting.dto.RestTimerCategoryOverrideState;
import com.liftcode.liftcode_server.setting.dto.RestTimerExerciseOverrideState;
import com.liftcode.liftcode_server.setting.repository.RestTimerCategoryOverrideRepository;
import com.liftcode.liftcode_server.setting.repository.RestTimerExerciseOverrideRepository;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.pull.PullRequest;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import jakarta.annotation.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.REST_TIMER_CATEGORY_OVERRIDE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.REST_TIMER_EXERCISE_OVERRIDE;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("휴식 타이머 오버라이드 push")
class SyncPushRestTimerOverrideTest extends SyncPushTestSupport {

    @Autowired
    private RestTimerCategoryOverrideRepository categoryOverrideRepository;

    @Autowired
    private RestTimerExerciseOverrideRepository exerciseOverrideRepository;

    @Test
    @DisplayName("카테고리 오버라이드를 만들고, null 로 비우고, 지운다")
    void createClearAndDeleteCategoryOverride() {
        User user = newUser();
        UUID overrideId = UUID.randomUUID();

        PushResponse created = push(user, categoryCreate(overrideId, "COMPOUND_UPPER", 120));
        flushAndClear();
        assertThat(loggedChanges(created)).containsExactly(new SyncChange(REST_TIMER_CATEGORY_OVERRIDE, overrideId,
                CREATE, 0, Map.of("category", "COMPOUND_UPPER", "duration", 120)));

        PushResponse cleared = push(user, new PushChange(REST_TIMER_CATEGORY_OVERRIDE, overrideId, UPDATE, 0,
                durationValues(null)));
        flushAndClear();
        assertThat(categoryOverrideRepository.findById(overrideId).orElseThrow().getDuration()).isNull();
        assertThat(loggedChanges(cleared)).containsExactly(new SyncChange(REST_TIMER_CATEGORY_OVERRIDE, overrideId,
                UPDATE, 1, durationValues(null)));

        push(user, new PushChange(REST_TIMER_CATEGORY_OVERRIDE, overrideId, DELETE, 1, null));
        flushAndClear();
        assertThat(categoryOverrideRepository.findById(overrideId)).isEmpty();
    }

    @Test
    @DisplayName("0 초는 대기를 끈다는 값으로 저장한다")
    void storeZeroDuration() {
        User user = newUser();
        UUID overrideId = UUID.randomUUID();

        push(user, categoryCreate(overrideId, "CORE", 0));
        flushAndClear();

        assertThat(categoryOverrideRepository.findById(overrideId).orElseThrow().getDuration()).isZero();
    }

    @Test
    @DisplayName("다른 기기가 같은 카테고리의 오버라이드를 먼저 만들었으면 CONFLICT 로 응답한다")
    void conflictOnSameCategory() {
        User user = newUser();
        UUID storedId = UUID.randomUUID();
        push(user, categoryCreate(storedId, "CORE", 60));
        flushAndClear();

        PushResult result = push(user, categoryCreate(UUID.randomUUID(), "CORE", 90)).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(REST_TIMER_CATEGORY_OVERRIDE, storedId, 0));
    }

    @Test
    @DisplayName("다른 카테고리의 오버라이드는 만든다")
    void createOverrideForAnotherCategory() {
        User user = newUser();
        push(user, categoryCreate(UUID.randomUUID(), "CORE", 60));
        flushAndClear();

        PushResult result = push(user, categoryCreate(UUID.randomUUID(), "BODYWEIGHT", 60)).results().get(0);

        assertThat(result.status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("한 operation 에서 같은 카테고리의 오버라이드를 지우고 다시 만들 수 있다")
    void deleteAndCreateAgainInOneOperation() {
        User user = newUser();
        UUID storedId = UUID.randomUUID();
        push(user, categoryCreate(storedId, "CORE", 60));
        flushAndClear();
        UUID overrideId = UUID.randomUUID();

        PushResult result = push(user,
                categoryCreate(overrideId, "CORE", 90),
                new PushChange(REST_TIMER_CATEGORY_OVERRIDE, storedId, DELETE, 0, null)).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(categoryOverrideRepository.findById(overrideId).orElseThrow().getDuration()).isEqualTo(90);
    }

    @Test
    @DisplayName("카테고리는 바꿀 수 없어 수정에서 보내면 요청을 거부한다")
    void rejectCategoryInUpdate() {
        User user = newUser();
        UUID overrideId = UUID.randomUUID();
        push(user, categoryCreate(overrideId, "CORE", 60));
        flushAndClear();

        assertThatThrownBy(() -> push(user, new PushChange(REST_TIMER_CATEGORY_OVERRIDE, overrideId, UPDATE, 0,
                Map.of("category", "BODYWEIGHT", "duration", 60))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unknown field 'category'");
    }

    @Test
    @DisplayName("음수 시간은 요청을 거부한다")
    void rejectNegativeDuration() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, categoryCreate(UUID.randomUUID(), "CORE", -1)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("duration");
    }

    @Test
    @DisplayName("소수 시간은 0 쪽으로 잘라 저장하지 않고 요청을 거부한다")
    void rejectFractionalDuration() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, categoryCreate(UUID.randomUUID(), "CORE", -0.5)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("duration");
        assertThatThrownBy(() -> push(user, categoryCreate(UUID.randomUUID(), "CORE", 90.7)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("duration");
    }

    @Test
    @DisplayName("운동 오버라이드를 만들고 고친다")
    void createAndUpdateExerciseOverride() {
        User user = newUser();
        UUID overrideId = UUID.randomUUID();
        push(user, exerciseCreate(overrideId, "barbell_bench_press", 180));
        flushAndClear();

        PushResponse response = push(user, new PushChange(REST_TIMER_EXERCISE_OVERRIDE, overrideId, UPDATE, 0,
                durationValues(150)));
        flushAndClear();

        assertThat(exerciseOverrideRepository.findById(overrideId).orElseThrow().getDuration()).isEqualTo(150);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(REST_TIMER_EXERCISE_OVERRIDE, overrideId, UPDATE, 1, Map.of("duration", 150)));
    }

    @Test
    @DisplayName("다른 기기가 같은 운동의 오버라이드를 먼저 만들었으면 CONFLICT 로 응답한다")
    void conflictOnSameExercise() {
        User user = newUser();
        UUID storedId = UUID.randomUUID();
        push(user, exerciseCreate(storedId, "plank", 30));
        flushAndClear();

        PushResult result = push(user, exerciseCreate(UUID.randomUUID(), "plank", 45)).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(REST_TIMER_EXERCISE_OVERRIDE, storedId, 0));
    }

    @Test
    @DisplayName("한 operation 에서 같은 운동의 오버라이드를 두 개 만들면 요청을 거부한다")
    void rejectTwoOverridesForOneExercise() {
        User user = newUser();

        assertThatThrownBy(() -> push(user,
                exerciseCreate(UUID.randomUUID(), "plank", 30),
                exerciseCreate(UUID.randomUUID(), "plank", 45)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("More than one rest timer override for exercise plank");
    }

    @Test
    @DisplayName("카탈로그에 없는 운동은 요청을 거부한다")
    void rejectUnknownExercise() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, exerciseCreate(UUID.randomUUID(), "not_an_exercise", 30)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Exercise not in the catalog");
    }

    @Test
    @DisplayName("pull 은 오버라이드의 키와 시간을 돌려준다")
    void pullOverrideStates() {
        User user = newUser();
        UUID categoryOverrideId = UUID.randomUUID();
        UUID exerciseOverrideId = UUID.randomUUID();
        push(user, categoryCreate(categoryOverrideId, "CORE", 60), exerciseCreate(exerciseOverrideId, "plank", null));
        flushAndClear();

        assertThat(syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L)).resources())
                .containsExactly(
                        PullResource.existing(REST_TIMER_CATEGORY_OVERRIDE, categoryOverrideId, 0,
                                new RestTimerCategoryOverrideState(RestTimerCategory.CORE, 60)),
                        PullResource.existing(REST_TIMER_EXERCISE_OVERRIDE, exerciseOverrideId, 0,
                                new RestTimerExerciseOverrideState("plank", null)));
    }

    private static PushChange categoryCreate(UUID overrideId, String category, @Nullable Number duration) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("category", category);
        values.put("duration", duration);
        return new PushChange(REST_TIMER_CATEGORY_OVERRIDE, overrideId, CREATE, null, values);
    }

    private static PushChange exerciseCreate(UUID overrideId, String exerciseId, @Nullable Integer duration) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("exerciseId", exerciseId);
        values.put("duration", duration);
        return new PushChange(REST_TIMER_EXERCISE_OVERRIDE, overrideId, CREATE, null, values);
    }

    private static Map<String, Object> durationValues(@Nullable Integer duration) {
        Map<String, Object> values = new HashMap<>();
        values.put("duration", duration);
        return values;
    }
}
