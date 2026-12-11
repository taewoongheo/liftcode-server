package com.liftcode.liftcode_server.sync.service.push.workoutset;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SET;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("WorkoutSet 수정 push")
class SyncPushWorkoutSetUpdateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("보낸 값으로 세트를 바꾸고 버전을 올리며, ChangeLog 에는 실제로 바뀐 필드만 기록한다")
    void updateSet() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID setId = givenWorkoutSet(user, exerciseId, "V0");

        PushResponse response = push(user, workoutSetUpdate(setId, 0,
                workoutSetUpdateValues(null, "k0", SetType.FAILURE, 5, 5)));
        flushAndClear();

        assertThat(response.results().get(0).resources()).containsExactly(new ResourceVersion(WORKOUT_SET, setId, 1));
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WORKOUT_SET, setId, UPDATE, 1,
                Map.of("sortKey", "k0", "setType", "FAILURE", "targetRepsMin", 5, "targetRepsMax", 5)));
        WorkoutSet set = findWorkoutSet(setId);
        assertThat(set.getSortKey()).isEqualTo("k0");
        assertThat(set.getSetType()).isEqualTo(SetType.FAILURE);
        assertThat(set.getTargetRepsMax()).isEqualTo(5);
    }

    @Test
    @DisplayName("부모를 null 로 보내면 세트를 그룹에서 빼고 새 그룹의 첫 세트로 만들며, ChangeLog 에 비운 부모를 null 로 기록한다")
    void takeSetOutOfGroup() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID drop = givenWorkoutSet(user, exerciseId, null, "V0", SetType.DROP);
        UUID dropChild = givenWorkoutSet(user, exerciseId, drop, "k0", SetType.DROP);

        PushResponse response = push(user, workoutSetUpdate(dropChild, 0,
                workoutSetUpdateValues(null, "k0", SetType.DROP, 8, 10)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findWorkoutSet(dropChild).getParentWorkoutSet()).isNull();
        Map<String, Object> clearedParent = new HashMap<>();
        clearedParent.put("parentWorkoutSetId", null);
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WORKOUT_SET, dropChild, UPDATE, 1, clearedParent));
    }

    @Test
    @DisplayName("다른 기기가 먼저 바꾼 세트를 수정하면 CONFLICT 로 응답한다")
    void conflictWhenBaseVersionStale() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID setId = givenWorkoutSet(user, exerciseId, "V0");
        push(user, workoutSetUpdate(setId, 0, workoutSetUpdateValues(null, "V0", SetType.WORKING, 5, 5)));
        flushAndClear();

        PushResult result = push(user, workoutSetUpdate(setId, 0,
                workoutSetUpdateValues(null, "V0", SetType.WORKING, 6, 6))).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_SET, setId, 1));
    }

    @Test
    @DisplayName("바뀐 필드만 보내면 나머지 필드가 빠져서 요청을 거부한다")
    void rejectChangedFieldsOnly() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID setId = givenWorkoutSet(user, exerciseId, "V0");

        assertThatThrownBy(() -> push(user, workoutSetUpdate(setId, 0, Map.of("sortKey", "k0"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Missing or invalid value");
    }

    @Test
    @DisplayName("workoutExerciseId 를 보내면 다른 운동으로 옮길 수 없어 요청을 거부한다")
    void rejectWorkoutExerciseId() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID setId = givenWorkoutSet(user, exerciseId, "V0");
        Map<String, Object> values = workoutSetValues(exerciseId, null, "V0", SetType.WORKING, 8, 10);

        assertThatThrownBy(() -> push(user, workoutSetUpdate(setId, 0, values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unknown field 'workoutExerciseId'");
    }
}
