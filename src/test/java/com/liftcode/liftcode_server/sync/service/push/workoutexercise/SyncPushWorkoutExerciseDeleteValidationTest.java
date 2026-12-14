package com.liftcode.liftcode_server.sync.service.push.workoutexercise;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("WorkoutExercise 삭제 push 입력 검증")
class SyncPushWorkoutExerciseDeleteValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("없는 운동을 지우면 요청을 거부한다")
    void rejectMissingExercise() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, workoutExerciseDelete(UUID.randomUUID(), 0)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Workout exercise not found");
    }

    @Test
    @DisplayName("다른 사용자의 운동을 지우면 요청을 거부하고 그 행은 남는다")
    void rejectExerciseOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID exerciseId = givenWorkoutExercise(owner, givenWorkout(owner, "Owner's"), "barbell_bench_press", "V0");

        assertThatThrownBy(() -> push(other, workoutExerciseDelete(exerciseId, 0)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(workoutExerciseRepository.existsById(exerciseId)).isTrue();
    }

    @Test
    @DisplayName("baseVersion 이 없으면 요청을 거부한다")
    void rejectMissingBaseVersion() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        PushChange change = new PushChange(WORKOUT_EXERCISE, exerciseId, DELETE, null, null);

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("base version");
    }

    @Test
    @DisplayName("values 가 있으면 요청을 거부한다")
    void rejectValues() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        PushChange change = new PushChange(WORKOUT_EXERCISE, exerciseId, DELETE, 0, Map.of("sortKey", "k0"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("must not have values");
    }
}
