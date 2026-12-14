package com.liftcode.liftcode_server.sync.service.push.workoutexercise;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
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
    @DisplayName("없는 Workout 에 운동을 추가하면 요청을 거부한다")
    void rejectMissingWorkout() {
        User user = newUser();

        assertThatThrownBy(() -> push(user,
                workoutExerciseCreate(UUID.randomUUID(), UUID.randomUUID(), "barbell_bench_press", "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Workout not found");
    }

    @Test
    @DisplayName("다른 사용자의 Workout 에 운동을 추가하면 요청을 거부한다")
    void rejectWorkoutOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID workoutId = givenWorkout(owner, "Owner's");
        UUID exerciseId = UUID.randomUUID();

        assertThatThrownBy(() -> push(other, workoutExerciseCreate(exerciseId, workoutId, "barbell_bench_press", "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(workoutExerciseRepository.existsById(exerciseId)).isFalse();
    }

    @Test
    @DisplayName("다른 사용자의 운동 ID 로 만들면 요청을 거부하고 그 운동은 그대로다")
    void rejectExerciseIdOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID exerciseId = givenWorkoutExercise(owner, givenWorkout(owner, "Owner's"), "barbell_bench_press", "V0");
        UUID otherWorkout = givenWorkout(other, "Other's");

        assertThatThrownBy(() -> push(other, workoutExerciseCreate(exerciseId, otherWorkout, "front_squat_barbell", "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(findWorkoutExercise(exerciseId).getExerciseKey()).isEqualTo("barbell_bench_press");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("exerciseKey 가 비어 있거나 공백뿐이면 요청을 거부한다")
    void rejectBlankExerciseKey(String exerciseKey) {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");

        assertThatThrownBy(() -> push(user, workoutExerciseCreate(UUID.randomUUID(), workoutId, exerciseKey, "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("exerciseKey");
    }

    @ParameterizedTest
    @ValueSource(strings = {"V", "00", "V00", "V!"})
    @DisplayName("sortKey 가 정규 fractional index 가 아니면 요청을 거부한다")
    void rejectNonCanonicalSortKey(String sortKey) {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");

        assertThatThrownBy(() -> push(user, workoutExerciseCreate(UUID.randomUUID(), workoutId, "barbell_bench_press", sortKey)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("canonical fractional index");
    }

    @Test
    @DisplayName("supersetWith 가 없으면 요청을 거부한다")
    void rejectMissingSupersetWith() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        Map<String, Object> values = new HashMap<>(workoutExerciseValues(workoutId, "barbell_bench_press", "V0", SupersetPartner.NONE));
        values.remove("supersetWith");

        assertThatThrownBy(() -> push(user, new PushChange(WORKOUT_EXERCISE, UUID.randomUUID(), CREATE, null, values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("supersetWith");
    }

    @ParameterizedTest
    @ValueSource(strings = {"BOTH", "next", ""})
    @DisplayName("supersetWith 가 NONE, PREVIOUS, NEXT 가 아니면 요청을 거부한다")
    void rejectUnknownSupersetWith(String supersetWith) {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        Map<String, Object> values = new HashMap<>(workoutExerciseValues(workoutId, "barbell_bench_press", "V0", SupersetPartner.NONE));
        values.put("supersetWith", supersetWith);

        assertThatThrownBy(() -> push(user, new PushChange(WORKOUT_EXERCISE, UUID.randomUUID(), CREATE, null, values)))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("세트는 별도 자원이라 values 에 sets 가 있으면 요청을 거부한다")
    void rejectSets() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        Map<String, Object> values = new HashMap<>(workoutExerciseValues(workoutId, "barbell_bench_press", "V0", SupersetPartner.NONE));
        values.put("sets", List.of());

        assertThatThrownBy(() -> push(user, new PushChange(WORKOUT_EXERCISE, UUID.randomUUID(), CREATE, null, values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unknown field 'sets'");
    }

    @Test
    @DisplayName("생성에 baseVersion 이 있으면 요청을 거부한다")
    void rejectBaseVersion() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        PushChange change = new PushChange(WORKOUT_EXERCISE, UUID.randomUUID(), CREATE, 0,
                workoutExerciseValues(workoutId, "barbell_bench_press", "V0", SupersetPartner.NONE));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("must not have a base version");
    }

    @Test
    @DisplayName("한 operation 에서 같은 Workout 에 같은 운동을 두 번 추가하면 요청을 거부한다")
    void rejectSameExerciseTwiceInOperation() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");

        assertThatThrownBy(() -> push(user,
                workoutExerciseCreate(UUID.randomUUID(), workoutId, "barbell_bench_press", "V0"),
                workoutExerciseCreate(UUID.randomUUID(), workoutId, "barbell_bench_press", "k0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("more than once");
    }

    @Test
    @DisplayName("짝 없이 슈퍼셋을 연결한 운동을 추가하면 요청을 거부한다")
    void rejectSupersetWithoutPartner() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        PushChange change = new PushChange(WORKOUT_EXERCISE, UUID.randomUUID(), CREATE, null,
                workoutExerciseValues(workoutId, "barbell_bench_press", "V0", SupersetPartner.NEXT));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Superset link broken");
    }

    @Test
    @DisplayName("카탈로그에 없는 운동이면 요청을 거부한다")
    void rejectExerciseNotInCatalog() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");

        assertThatThrownBy(() -> push(user, workoutExerciseCreate(UUID.randomUUID(), workoutId, "moon_press", "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Exercise not in the catalog: moon_press");
    }
}
