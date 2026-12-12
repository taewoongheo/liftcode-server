package com.liftcode.liftcode_server.sync.service.push.workoutset;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SET;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("WorkoutSet 생성 push")
class SyncPushWorkoutSetCreateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("세트를 추가하면 저장하고, ChangeLog 에 버전 0 과 null 을 포함한 모든 값을 기록한다")
    void createSet() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID setId = UUID.randomUUID();
        Map<String, Object> values = workoutSetValues(exerciseId, null, "V0", SetType.WORKING, 8, 10);

        PushResponse response = push(user, workoutSetCreate(setId, values));
        flushAndClear();

        assertThat(response.results().get(0).resources()).containsExactly(new ResourceVersion(WORKOUT_SET, setId, 0));
        WorkoutSet set = findWorkoutSet(setId);
        assertThat(set.getWorkoutExercise().getId()).isEqualTo(exerciseId);
        assertThat(set.getTargetRepsMin()).isEqualTo(8);
        assertThat(set.getTargetRepsMax()).isEqualTo(10);
        assertThat(set.getTargetDistance()).isNull();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WORKOUT_SET, setId, CREATE, 0, values));
    }

    @Test
    @DisplayName("드롭 세트의 첫 세트와 그 뒤 세트를 함께 추가하면 뒤 세트가 첫 세트를 부모로 가진다")
    void createDropSetGroup() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID first = UUID.randomUUID();
        UUID next = UUID.randomUUID();

        PushResult result = push(user,
                workoutSetCreate(first, workoutSetValues(exerciseId, null, "V0", SetType.DROP, 8, 10)),
                workoutSetCreate(next, workoutSetValues(exerciseId, first, "k0", SetType.DROP, 8, 10)))
                .results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(findWorkoutSet(next).getParentWorkoutSet().getId()).isEqualTo(first);
    }

    @Test
    @DisplayName("시간을 재는 운동은 반복 수 없이 시간 목표만 가진 세트를 추가한다")
    void createTimedSet() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Core"), "plank", "V0");
        UUID setId = UUID.randomUUID();
        Map<String, Object> values = workoutSetValues(exerciseId, null, "V0", SetType.WORKING, null, null);
        values.put("targetDurationSeconds", 60);

        PushResult result = push(user, workoutSetCreate(setId, values)).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(findWorkoutSet(setId).getTargetDurationSeconds()).isEqualTo(60);
    }

    @Test
    @DisplayName("맨몸 스쿼트는 앱이 반복 수를 비워 둘 수 있게 하므로 반복 수 없는 세트를 받는다")
    void allowEmptyRepsForBodyweightSquat() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Legs"), "squat_bodyweight", "V0");

        PushResult result = push(user, workoutSetCreate(UUID.randomUUID(),
                workoutSetValues(exerciseId, null, "V0", SetType.WORKING, null, null))).results().get(0);

        assertThat(result.status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("운동 교체는 옛 운동 삭제와 새 운동 생성이고, 옛 세트는 함께 지워지고 복사한 세트가 새 운동에 생긴다")
    void swapExerciseWithCopiedSets() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID oldExercise = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");
        UUID oldSet = givenWorkoutSet(user, oldExercise, "V0");
        UUID newExercise = UUID.randomUUID();
        UUID copiedSet = UUID.randomUUID();

        PushResult result = push(user,
                workoutExerciseDelete(oldExercise, 0),
                workoutExerciseCreate(newExercise, workoutId, "bench_press_dumbbell", "V0"),
                workoutSetCreate(copiedSet, workoutSetValues(newExercise, null, "V0", SetType.WORKING, 8, 10)))
                .results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(workoutSetRepository.findById(oldSet)).isEmpty();
        assertThat(findWorkoutSet(copiedSet).getWorkoutExercise().getId()).isEqualTo(newExercise);
    }

    @Test
    @DisplayName("다른 세트가 이미 쓰는 정렬 키로 추가하면 CONFLICT 로 응답하고 그 세트를 담는다")
    void conflictWhenSortKeyTaken() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID holder = givenWorkoutSet(user, exerciseId, "V0");
        UUID setId = UUID.randomUUID();

        PushResult result = push(user, workoutSetCreate(setId,
                workoutSetValues(exerciseId, null, "V0", SetType.WORKING, 8, 10))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_SET, holder, 0));
        assertThat(workoutSetRepository.findById(setId)).isEmpty();
    }

    @Test
    @DisplayName("다른 기기가 그룹 뒤에 세트를 추가한 뒤 그 뒤에 그룹 세트를 추가하면 CONFLICT 로 응답한다")
    void conflictWhenSetAddedAfterOtherSet() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID drop = givenWorkoutSet(user, exerciseId, null, "V0", SetType.DROP);
        UUID working = givenWorkoutSet(user, exerciseId, "d0");
        UUID dropChild = UUID.randomUUID();

        PushResult result = push(user, workoutSetCreate(dropChild,
                workoutSetValues(exerciseId, drop, "k0", SetType.DROP, 8, 10))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactlyInAnyOrder(
                new ResourceVersion(WORKOUT_SET, drop, 0), new ResourceVersion(WORKOUT_SET, working, 0));
        assertThat(workoutSetRepository.findById(dropChild)).isEmpty();
    }

    @Test
    @DisplayName("세트가 이미 20개인 운동에 추가하면 CONFLICT 로 응답하고 저장된 세트를 담는다")
    void conflictWhenSetLimitPassed() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        List<UUID> setIds = new ArrayList<>();
        for (char key = 'a'; key < 'a' + 20; key++) {
            setIds.add(givenWorkoutSet(user, exerciseId, key + "0"));
        }

        PushResult result = push(user, workoutSetCreate(UUID.randomUUID(),
                workoutSetValues(exerciseId, null, "u0", SetType.WORKING, 8, 10))).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).extracting(ResourceVersion::resourceId).containsExactlyInAnyOrderElementsOf(setIds);
    }

    @Test
    @DisplayName("다른 기기가 측정 방식이 다른 운동으로 바꾼 걸 모르고 맞지 않는 세트를 추가하면 CONFLICT 로 응답하고 그 운동을 담는다")
    void conflictWhenExerciseSwappedByAnotherDevice() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        push(user, workoutExerciseUpdate(exerciseId, 0, workoutExerciseUpdateValues("plank", "V0", SupersetPartner.NONE)));
        flushAndClear();
        UUID setId = UUID.randomUUID();

        PushResult result = push(user, workoutSetCreate(setId,
                workoutSetValues(exerciseId, null, "V0", SetType.DROP, 8, 10))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, exerciseId, 1));
        assertThat(workoutSetRepository.findById(setId)).isEmpty();
    }
}
