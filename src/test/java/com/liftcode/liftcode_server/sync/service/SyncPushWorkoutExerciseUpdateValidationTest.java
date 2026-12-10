package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("WorkoutExercise 수정 push 입력 검증")
class SyncPushWorkoutExerciseUpdateValidationTest extends SyncPushTestSupport {

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("교체할 exerciseKey 가 비어 있거나 공백뿐이면 요청을 거부하고 운동은 그대로다")
    void rejectBlankExerciseKey(String exerciseKey) {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "bench-press", "V0");

        assertThatThrownBy(() -> push(user, workoutExerciseUpdate(exerciseId, 0, Map.of("exerciseKey", exerciseKey))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("exerciseKey");

        assertThat(findWorkoutExercise(exerciseId).getExerciseKey()).isEqualTo("bench-press");
    }

    @Test
    @DisplayName("workoutId 를 보내면 다른 Workout 으로 옮길 수 없어 요청을 거부한다")
    void rejectWorkoutId() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "bench-press", "V0");
        UUID otherWorkout = givenWorkout(user, "Pull");

        assertThatThrownBy(() -> push(user,
                workoutExerciseUpdate(exerciseId, 0, Map.of("workoutId", otherWorkout.toString()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unknown field 'workoutId'");
    }

    @Test
    @DisplayName("없는 운동을 수정하면 요청을 거부한다")
    void rejectMissingExercise() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, workoutExerciseUpdate(UUID.randomUUID(), 0, Map.of("sortKey", "k0"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Workout exercise not found");
    }

    @Test
    @DisplayName("다른 사용자의 운동을 수정하면 요청을 거부하고 그 행은 바뀌지 않는다")
    void rejectExerciseOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID exerciseId = givenWorkoutExercise(owner, givenWorkout(owner, "Owner's"), "bench-press", "V0");

        assertThatThrownBy(() -> push(other, workoutExerciseUpdate(exerciseId, 0, Map.of("sortKey", "k0"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(findWorkoutExercise(exerciseId).getSortKey()).isEqualTo("V0");
    }

    @Test
    @DisplayName("baseVersion 이 없으면 요청을 거부한다")
    void rejectMissingBaseVersion() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "bench-press", "V0");
        PushChange change = new PushChange(WORKOUT_EXERCISE, exerciseId, UPDATE, null, Map.of("sortKey", "k0"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("base version");
    }

    @Test
    @DisplayName("values 가 비어 있으면 요청을 거부한다")
    void rejectEmptyValues() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "bench-press", "V0");

        assertThatThrownBy(() -> push(user, workoutExerciseUpdate(exerciseId, 0, Map.of())))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("supersetWithNext 를 null 로 보내면 요청을 거부한다")
    void rejectNullSupersetWithNext() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "bench-press", "V0");
        Map<String, Object> values = new HashMap<>();
        values.put("supersetWithNext", null);

        assertThatThrownBy(() -> push(user, workoutExerciseUpdate(exerciseId, 0, values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("supersetWithNext");
    }

    @Test
    @DisplayName("같은 Workout 의 다른 운동이 쓰는 sortKey 로 옮기면 요청을 거부한다")
    void rejectUsedSortKey() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID moved = givenWorkoutExercise(user, workoutId, "bench-press", "V0");
        givenWorkoutExercise(user, workoutId, "barbell-squat", "k0");

        assertThatThrownBy(() -> push(user, workoutExerciseUpdate(moved, 0, Map.of("sortKey", "k0"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Sort key already used");

        assertThat(findWorkoutExercise(moved).getSortKey()).isEqualTo("V0");
    }
}
