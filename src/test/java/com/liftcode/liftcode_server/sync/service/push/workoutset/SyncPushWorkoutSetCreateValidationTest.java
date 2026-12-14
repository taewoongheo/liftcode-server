package com.liftcode.liftcode_server.sync.service.push.workoutset;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("WorkoutSet 생성 push 입력 검증")
class SyncPushWorkoutSetCreateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("빠진 필드가 있으면 null 을 허용하는 필드라도 요청을 거부한다")
    void rejectMissingField() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        Map<String, Object> values = workoutSetValues(exerciseId, null, "V0", SetType.WORKING, 8, 10);
        values.remove("targetDistance");

        assertThatThrownBy(() -> push(user, workoutSetCreate(UUID.randomUUID(), values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("targetDistance");
    }

    @Test
    @DisplayName("같은 operation 에서 만든 시간을 재는 운동에 드롭 세트를 추가하면 요청을 거부한다")
    void rejectSetTypeNotAllowed() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Core");
        UUID exerciseId = UUID.randomUUID();

        assertThatThrownBy(() -> push(user,
                workoutExerciseCreate(exerciseId, workoutId, "plank", "V0"),
                workoutSetCreate(UUID.randomUUID(), workoutSetValues(exerciseId, null, "V0", SetType.DROP, null, null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("DROP is not allowed for TIME");
    }

    @Test
    @DisplayName("같은 operation 에서 만든 반복 수를 세는 운동의 세트에 반복 수 목표가 없으면 요청을 거부한다")
    void rejectMissingReps() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID exerciseId = UUID.randomUUID();

        assertThatThrownBy(() -> push(user,
                workoutExerciseCreate(exerciseId, workoutId, "barbell_bench_press", "V0"),
                workoutSetCreate(UUID.randomUUID(), workoutSetValues(exerciseId, null, "V0", SetType.WORKING, null, null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("targetRepsMin");
    }

    @Test
    @DisplayName("최소 반복 수가 최대보다 크면 요청을 거부한다")
    void rejectRepsRangeInverted() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");

        assertThatThrownBy(() -> push(user, workoutSetCreate(UUID.randomUUID(),
                workoutSetValues(exerciseId, null, "V0", SetType.WORKING, 10, 8))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("targetRepsMin");
    }

    @Test
    @DisplayName("그룹 세트를 첫 세트보다 먼저 보내면 요청을 거부하고 아무것도 저장하지 않는다")
    void rejectChildSentBeforeParent() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID first = UUID.randomUUID();
        UUID next = UUID.randomUUID();

        assertThatThrownBy(() -> push(user,
                workoutSetCreate(next, workoutSetValues(exerciseId, first, "k0", SetType.DROP, 8, 10)),
                workoutSetCreate(first, workoutSetValues(exerciseId, null, "V0", SetType.DROP, 8, 10))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("sent after its child");
    }

    @Test
    @DisplayName("한 operation 안에서 그룹 사이에 다른 세트를 넣으면 요청을 거부한다")
    void rejectGroupBrokenByOperation() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID first = UUID.randomUUID();

        assertThatThrownBy(() -> push(user,
                workoutSetCreate(first, workoutSetValues(exerciseId, null, "V0", SetType.DROP, 8, 10)),
                workoutSetCreate(UUID.randomUUID(), workoutSetValues(exerciseId, null, "d0", SetType.WORKING, 8, 10)),
                workoutSetCreate(UUID.randomUUID(), workoutSetValues(exerciseId, first, "k0", SetType.DROP, 8, 10))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Set group broken");
    }

    @Test
    @DisplayName("다른 운동의 세트를 부모로 보내면 요청을 거부한다")
    void rejectParentInOtherExercise() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID bench = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");
        UUID row = givenWorkoutExercise(user, workoutId, "bent_over_row_barbell", "k0");
        UUID drop = givenWorkoutSet(user, bench, null, "V0", SetType.DROP);

        assertThatThrownBy(() -> push(user, workoutSetCreate(UUID.randomUUID(),
                workoutSetValues(row, drop, "V0", SetType.DROP, 8, 10))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Set group broken");
    }

    @Test
    @DisplayName("한 operation 이 혼자 세트를 20개 넘게 추가하면 요청을 거부한다")
    void rejectSetLimitPassedByOperation() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        List<PushChange> changes = new ArrayList<>();
        for (char key = 'a'; key < 'a' + 21; key++) {
            changes.add(workoutSetCreate(UUID.randomUUID(),
                    workoutSetValues(exerciseId, null, key + "0", SetType.WORKING, 8, 10)));
        }

        assertThatThrownBy(() -> push(user, changes.toArray(PushChange[]::new)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("more than 20 sets");
        assertThat(workoutSetRepository.findAllInExercises(user, List.of(exerciseId))).isEmpty();
    }
}
