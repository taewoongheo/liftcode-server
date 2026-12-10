package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("WorkoutExercise 생성 push 입력 검증")
class SyncPushWorkoutExerciseCreateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("ID 가 workoutId 와 exerciseKey 로 계산한 값이 아니면 요청을 거부한다")
    void rejectIdNotDerivedFromKey() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        PushChange change = new PushChange(WORKOUT_EXERCISE, UUID.randomUUID(), CREATE, null,
                workoutExerciseValues(workoutId, "bench-press", "V0", false));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("must be derived from workoutId and exerciseKey");
    }

    @Test
    @DisplayName("없는 Workout 에 운동을 추가하면 요청을 거부한다")
    void rejectMissingWorkout() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, workoutExerciseCreate(UUID.randomUUID(), "bench-press", "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Workout not found");
    }

    @Test
    @DisplayName("다른 사용자의 Workout 에 운동을 추가하면 요청을 거부한다")
    void rejectWorkoutOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID workoutId = givenWorkout(owner, "Owner's");

        assertThatThrownBy(() -> push(other, workoutExerciseCreate(workoutId, "bench-press", "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(workoutExerciseRepository.existsById(WorkoutExercise.idOf(workoutId, "bench-press"))).isFalse();
    }

    @Test
    @DisplayName("같은 Workout 의 다른 운동이 쓰는 sortKey 면 요청을 거부한다")
    void rejectUsedSortKey() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        givenWorkoutExercise(user, workoutId, "bench-press", "V0");

        assertThatThrownBy(() -> push(user, workoutExerciseCreate(workoutId, "barbell-squat", "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Sort key already used");
    }

    @Test
    @DisplayName("한 operation 에서 같은 운동을 두 번 추가하면 같은 ID 라서 요청을 거부한다")
    void rejectSameExerciseTwiceInOperation() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");

        assertThatThrownBy(() -> push(user,
                workoutExerciseCreate(workoutId, "bench-press", "V0"),
                workoutExerciseCreate(workoutId, "bench-press", "k0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Duplicate resource");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("exerciseKey 가 비어 있거나 공백뿐이면 요청을 거부한다")
    void rejectBlankExerciseKey(String exerciseKey) {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");

        assertThatThrownBy(() -> push(user, workoutExerciseCreate(workoutId, exerciseKey, "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("exerciseKey");
    }

    @ParameterizedTest
    @ValueSource(strings = {"V", "00", "V00", "V!"})
    @DisplayName("sortKey 가 정규 fractional index 가 아니면 요청을 거부한다")
    void rejectNonCanonicalSortKey(String sortKey) {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");

        assertThatThrownBy(() -> push(user, workoutExerciseCreate(workoutId, "bench-press", sortKey)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("canonical fractional index");
    }

    @Test
    @DisplayName("supersetWithNext 가 없으면 요청을 거부한다")
    void rejectMissingSupersetWithNext() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        Map<String, Object> values = new HashMap<>(workoutExerciseValues(workoutId, "bench-press", "V0", false));
        values.remove("supersetWithNext");
        PushChange change = new PushChange(
                WORKOUT_EXERCISE, WorkoutExercise.idOf(workoutId, "bench-press"), CREATE, null, values);

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("supersetWithNext");
    }

    @Test
    @DisplayName("세트는 별도 자원이라 values 에 sets 가 있으면 요청을 거부한다")
    void rejectSets() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        Map<String, Object> values = new HashMap<>(workoutExerciseValues(workoutId, "bench-press", "V0", false));
        values.put("sets", List.of());
        PushChange change = new PushChange(
                WORKOUT_EXERCISE, WorkoutExercise.idOf(workoutId, "bench-press"), CREATE, null, values);

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unknown field 'sets'");
    }

    @Test
    @DisplayName("생성에 baseVersion 이 있으면 요청을 거부한다")
    void rejectBaseVersion() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        PushChange change = new PushChange(WORKOUT_EXERCISE, WorkoutExercise.idOf(workoutId, "bench-press"), CREATE, 0,
                workoutExerciseValues(workoutId, "bench-press", "V0", false));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("must not have a base version");
    }
}
