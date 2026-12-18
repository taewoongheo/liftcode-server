package com.liftcode.liftcode_server.sync.service.push.warmup;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.pull.PullRequest;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.warmup.domain.WarmupDefaultScheme;
import com.liftcode.liftcode_server.warmup.domain.WarmupScheme;
import com.liftcode.liftcode_server.warmup.domain.WarmupStep;
import com.liftcode.liftcode_server.warmup.dto.WarmupDefaultSchemeState;
import com.liftcode.liftcode_server.warmup.dto.WarmupSchemeState;
import com.liftcode.liftcode_server.warmup.dto.WarmupStepState;
import com.liftcode.liftcode_server.warmup.repository.WarmupDefaultSchemeRepository;
import com.liftcode.liftcode_server.warmup.repository.WarmupSchemeRepository;
import jakarta.annotation.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WARMUP_DEFAULT_SCHEME;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WARMUP_SCHEME;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("워밍업 스킴 push")
class SyncPushWarmupSchemeTest extends SyncPushTestSupport {

    @Autowired
    private WarmupSchemeRepository schemeRepository;

    @Autowired
    private WarmupDefaultSchemeRepository defaultSchemeRepository;

    @Test
    @DisplayName("운동별 스킴을 만들면 단계 순서대로 저장하고 기록한다")
    void createExerciseScheme() {
        User user = newUser();
        UUID schemeId = UUID.randomUUID();
        List<Map<String, Object>> steps = List.of(step(50, 8), step(70, 3), step(85, null));

        PushResponse response = push(user, schemeCreate(schemeId, "barbell_bench_press", steps));
        flushAndClear();

        WarmupScheme scheme = schemeRepository.findById(schemeId).orElseThrow();
        assertThat(scheme.getExerciseKey()).isEqualTo("barbell_bench_press");
        assertThat(scheme.getSteps()).containsExactly(
                new WarmupStep(50, 8), new WarmupStep(70, 3), new WarmupStep(85, null));
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WARMUP_SCHEME, schemeId, CREATE, 0,
                schemeValues("barbell_bench_press", steps)));
    }

    @Test
    @DisplayName("운동별 스킴은 exerciseKey 가 있어야 한다")
    void rejectExerciseSchemeWithoutExerciseKey() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, schemeCreate(UUID.randomUUID(), null, List.of(step(40, 8)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Missing or invalid value for field 'exerciseKey'");
    }

    @Test
    @DisplayName("기본값은 별도 리소스로, 무작위 ID 로 만들고 기록한다")
    void createDefault() {
        User user = newUser();
        UUID schemeId = UUID.randomUUID();
        List<Map<String, Object>> steps = List.of(step(40, 8), step(60, null));

        PushResponse response = push(user, defaultCreate(schemeId, steps));
        flushAndClear();

        WarmupDefaultScheme scheme = defaultSchemeRepository.findById(schemeId).orElseThrow();
        assertThat(scheme.getUser().getId()).isEqualTo(user.getId());
        assertThat(scheme.getSteps()).containsExactly(new WarmupStep(40, 8), new WarmupStep(60, null));
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(WARMUP_DEFAULT_SCHEME, schemeId, CREATE, 0, Map.of("steps", steps)));
    }

    @Test
    @DisplayName("다른 기기가 기본값을 먼저 만들었으면 CONFLICT 로 응답하고 그 기본값을 담는다")
    void conflictWhenAnotherDeviceCreatedDefault() {
        User user = newUser();
        UUID storedId = givenDefault(user);

        PushResult result = push(user, defaultCreate(UUID.randomUUID(), List.of(step(60, 5)))).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WARMUP_DEFAULT_SCHEME, storedId, 0));
    }

    @Test
    @DisplayName("다른 기기가 같은 운동의 스킴을 먼저 만들었으면 CONFLICT 로 응답한다")
    void conflictWhenAnotherDeviceCreatedExerciseScheme() {
        User user = newUser();
        UUID storedId = givenScheme(user, "plank");

        PushResult result = push(user, schemeCreate(UUID.randomUUID(), "plank", List.of(step(60, 5)))).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WARMUP_SCHEME, storedId, 0));
    }

    @Test
    @DisplayName("저장된 스킴을 고치면서 같은 운동의 스킴을 또 만들면, 클라가 이미 본 스킴과 겹치므로 요청을 거부한다")
    void rejectUpdateAndCreateForOneExercise() {
        User user = newUser();
        UUID storedId = givenScheme(user, "plank");

        assertThatThrownBy(() -> push(user,
                schemeUpdate(storedId, 0, List.of(step(50, 6))),
                schemeCreate(UUID.randomUUID(), "plank", List.of(step(60, 5)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("More than one warmup scheme for exercise plank");
    }

    @Test
    @DisplayName("기본값이 있어도 운동별 스킴을, 운동별 스킴이 있어도 기본값을 만든다")
    void defaultAndExerciseSchemesDoNotConflict() {
        User user = newUser();
        givenScheme(user, "plank");

        PushResult result = push(user, defaultCreate(UUID.randomUUID(), List.of(step(60, 5)))).results().get(0);
        flushAndClear();
        PushResult next = push(user, schemeCreate(UUID.randomUUID(), "barbell_bench_press", List.of(step(60, 5))))
                .results().get(0);

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(next.status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("한 operation 에서 기본값을 두 개 만들면 요청을 거부한다")
    void rejectTwoDefaultsInOneOperation() {
        User user = newUser();

        assertThatThrownBy(() -> push(user,
                defaultCreate(UUID.randomUUID(), List.of(step(40, 8))),
                defaultCreate(UUID.randomUUID(), List.of(step(60, 5)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("more than one default warmup scheme");
    }

    @Test
    @DisplayName("초기화(DELETE)한 기본값을 같은 operation 에서 새 ID 로 다시 만들 수 있다")
    void resetAndCreateDefaultAgain() {
        User user = newUser();
        UUID storedId = givenDefault(user);
        UUID schemeId = UUID.randomUUID();

        PushResult result = push(user,
                defaultCreate(schemeId, List.of(step(55, 6))),
                new PushChange(WARMUP_DEFAULT_SCHEME, storedId, DELETE, 0, null)).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(defaultSchemeRepository.findById(storedId)).isEmpty();
        assertThat(defaultSchemeRepository.findById(schemeId)).isPresent();
    }

    @Test
    @DisplayName("기본값의 단계를 고치면 버전을 올리고, 같은 단계면 올리지 않는다")
    void updateDefaultSteps() {
        User user = newUser();
        UUID schemeId = givenDefault(user);
        List<Map<String, Object>> steps = List.of(step(50, 5), step(75, 3));

        PushResponse response = push(user, new PushChange(WARMUP_DEFAULT_SCHEME, schemeId, UPDATE, 0,
                Map.of("steps", steps)));
        flushAndClear();
        PushResponse same = push(user, new PushChange(WARMUP_DEFAULT_SCHEME, schemeId, UPDATE, 1,
                Map.of("steps", steps)));
        flushAndClear();

        WarmupDefaultScheme scheme = defaultSchemeRepository.findById(schemeId).orElseThrow();
        assertThat(scheme.getVersion()).isEqualTo(1);
        assertThat(scheme.getSteps()).containsExactly(new WarmupStep(50, 5), new WarmupStep(75, 3));
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(WARMUP_DEFAULT_SCHEME, schemeId, UPDATE, 1, Map.of("steps", steps)));
        assertThat(loggedChanges(same)).containsExactly(
                new SyncChange(WARMUP_DEFAULT_SCHEME, schemeId, UPDATE, 1, Map.of()));
    }

    @Test
    @DisplayName("기본값의 단계도 범위를 벗어나면 요청을 거부한다")
    void rejectInvalidDefaultSteps() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, defaultCreate(UUID.randomUUID(), List.of())))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("at least one step");
        assertThatThrownBy(() -> push(user, defaultCreate(UUID.randomUUID(), List.of(step(101, 5)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("weightPercentage");
        assertThatThrownBy(() -> push(user, defaultCreate(UUID.randomUUID(), Collections.nCopies(11, step(50, 5)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("at most 10 steps");
        push(user, defaultCreate(UUID.randomUUID(), Collections.nCopies(10, step(50, 5))));
    }

    @Test
    @DisplayName("단계를 고치면 버전을 올리고 단계 전체를 기록한다")
    void updateSteps() {
        User user = newUser();
        UUID schemeId = givenScheme(user, "plank");
        List<Map<String, Object>> steps = List.of(step(30, 10), step(60, 5));

        PushResponse response = push(user, schemeUpdate(schemeId, 0, steps));
        flushAndClear();

        WarmupScheme scheme = schemeRepository.findById(schemeId).orElseThrow();
        assertThat(scheme.getVersion()).isEqualTo(1);
        assertThat(scheme.getSteps()).containsExactly(new WarmupStep(30, 10), new WarmupStep(60, 5));
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(WARMUP_SCHEME, schemeId, UPDATE, 1, Map.of("steps", steps)));
    }

    @Test
    @DisplayName("같은 단계로 고치면 버전을 올리지 않고 값을 기록하지 않는다")
    void updateWithSameSteps() {
        User user = newUser();
        UUID schemeId = givenScheme(user, "plank");

        PushResponse response = push(user, schemeUpdate(schemeId, 0, List.of(step(40, 8))));
        flushAndClear();

        assertThat(schemeRepository.findById(schemeId).orElseThrow().getVersion()).isZero();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WARMUP_SCHEME, schemeId, UPDATE, 0, Map.of()));
    }

    @Test
    @DisplayName("다른 기기가 먼저 초기화했으면 고치지 못하고 요청을 거부한다")
    void rejectUpdateAfterReset() {
        User user = newUser();
        UUID schemeId = givenScheme(user, "plank");
        push(user, new PushChange(WARMUP_SCHEME, schemeId, DELETE, 0, null));
        flushAndClear();

        assertThatThrownBy(() -> push(user, schemeUpdate(schemeId, 0, List.of(step(30, 10)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Warmup scheme not found");
    }

    @Test
    @DisplayName("exerciseKey 는 바꿀 수 없어 수정에서 보내면 요청을 거부한다")
    void rejectExerciseKeyInUpdate() {
        User user = newUser();
        UUID schemeId = givenScheme(user, "plank");

        assertThatThrownBy(() -> push(user, new PushChange(WARMUP_SCHEME, schemeId, UPDATE, 0,
                schemeValues("barbell_bench_press", List.of(step(40, 8))))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unknown field 'exerciseKey'");
    }

    @Test
    @DisplayName("단계가 없거나 범위를 벗어나면 요청을 거부한다")
    void rejectInvalidSteps() {
        User user = newUser();
        Map<String, Object> missingPercentage = new HashMap<>();
        missingPercentage.put("reps", 5);

        assertThatThrownBy(() -> push(user, schemeCreate(UUID.randomUUID(), "plank", List.of())))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("at least one step");
        assertThatThrownBy(() -> push(user, schemeCreate(UUID.randomUUID(), "plank", List.of(step(101, 5)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("weightPercentage");
        assertThatThrownBy(() -> push(user, schemeCreate(UUID.randomUUID(), "plank", Collections.nCopies(11, step(50, 5)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("at most 10 steps");
        assertThatThrownBy(() -> push(user, schemeCreate(UUID.randomUUID(), "plank", List.of(step(50, 0)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("reps");
        assertThatThrownBy(() -> push(user, schemeCreate(UUID.randomUUID(), "plank", List.of(missingPercentage))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("weightPercentage");
    }

    @Test
    @DisplayName("카탈로그에 없는 운동은 요청을 거부한다")
    void rejectUnknownExercise() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, schemeCreate(UUID.randomUUID(), "not_an_exercise", List.of(step(40, 8)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Exercise not in the catalog");
    }

    @Test
    @DisplayName("pull 은 운동별 스킴과 기본값을 각자의 타입으로 돌려준다")
    void pullStates() {
        User user = newUser();
        UUID schemeId = givenScheme(user, "plank");
        UUID defaultId = givenDefault(user);

        assertThat(syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L)).resources())
                .containsExactlyInAnyOrder(
                        PullResource.existing(WARMUP_SCHEME, schemeId, 0,
                                new WarmupSchemeState("plank", List.of(new WarmupStepState(40, 8)))),
                        PullResource.existing(WARMUP_DEFAULT_SCHEME, defaultId, 0,
                                new WarmupDefaultSchemeState(List.of(new WarmupStepState(40, 8)))));
    }

    private UUID givenDefault(User user) {
        UUID schemeId = UUID.randomUUID();
        push(user, defaultCreate(schemeId, List.of(step(40, 8))));
        flushAndClear();
        return schemeId;
    }

    private static PushChange defaultCreate(UUID schemeId, List<Map<String, Object>> steps) {
        return new PushChange(WARMUP_DEFAULT_SCHEME, schemeId, CREATE, null, Map.of("steps", steps));
    }

    private UUID givenScheme(User user, String exerciseKey) {
        UUID schemeId = UUID.randomUUID();
        push(user, schemeCreate(schemeId, exerciseKey, List.of(step(40, 8))));
        flushAndClear();
        return schemeId;
    }

    private static PushChange schemeCreate(UUID schemeId, @Nullable String exerciseKey,
                                           List<Map<String, Object>> steps) {
        return new PushChange(WARMUP_SCHEME, schemeId, CREATE, null, schemeValues(exerciseKey, steps));
    }

    private static PushChange schemeUpdate(UUID schemeId, int baseVersion, List<Map<String, Object>> steps) {
        return new PushChange(WARMUP_SCHEME, schemeId, UPDATE, baseVersion, Map.of("steps", steps));
    }

    private static Map<String, Object> schemeValues(@Nullable String exerciseKey, List<Map<String, Object>> steps) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("exerciseKey", exerciseKey);
        values.put("steps", steps);
        return values;
    }

    /** A step as the change log records it: the percentage as a double and the reps as sent. */
    private static Map<String, Object> step(double weightPercentage, @Nullable Integer reps) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("weightPercentage", weightPercentage);
        step.put("reps", reps);
        return step;
    }
}
