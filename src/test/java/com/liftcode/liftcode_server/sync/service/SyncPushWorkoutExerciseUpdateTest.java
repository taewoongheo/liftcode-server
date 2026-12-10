package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("WorkoutExercise 수정 push")
class SyncPushWorkoutExerciseUpdateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("sortKey 를 바꾸면 운동을 옮기고 버전 1 로 기록한다")
    void moveExercise() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "bench-press", "V0");

        PushResponse response = push(user, workoutExerciseUpdate(exerciseId, 0, Map.of("sortKey", "k0")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, exerciseId, 1));
        assertThat(findWorkoutExercise(exerciseId).getSortKey()).isEqualTo("k0");
        assertThat(loggedChanges(response))
                .containsExactly(new SyncChange(WORKOUT_EXERCISE, exerciseId, UPDATE, 1, Map.of("sortKey", "k0")));
    }

    @Test
    @DisplayName("두 운동을 슈퍼셋으로 연결하면 한 operation 에서 양쪽을 모두 바꾸고 둘 다 버전 1 로 기록한다")
    void linkSuperset() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID first = givenWorkoutExercise(user, workoutId, "bench-press", "V0");
        UUID second = givenWorkoutExercise(user, workoutId, "barbell-row", "k0");

        PushResponse response = push(user,
                workoutExerciseUpdate(first, 0, Map.of("supersetWith", "NEXT")),
                workoutExerciseUpdate(second, 0, Map.of("supersetWith", "PREVIOUS")));
        flushAndClear();

        assertThat(findWorkoutExercise(first).getSupersetWith()).isEqualTo(SupersetPartner.NEXT);
        assertThat(findWorkoutExercise(second).getSupersetWith()).isEqualTo(SupersetPartner.PREVIOUS);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(WORKOUT_EXERCISE, first, UPDATE, 1, Map.of("supersetWith", "NEXT")),
                new SyncChange(WORKOUT_EXERCISE, second, UPDATE, 1, Map.of("supersetWith", "PREVIOUS")));
    }

    @Test
    @DisplayName("다른 기기가 먼저 연결한 운동을 또 연결하면 그 운동의 버전이 올라 있어 CONFLICT 로 응답하고 아무것도 바꾸지 않는다")
    void conflictWhenLinksShareExercise() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID first = givenWorkoutExercise(user, workoutId, "bench-press", "V0");
        UUID second = givenWorkoutExercise(user, workoutId, "barbell-row", "k0");
        UUID third = givenWorkoutExercise(user, workoutId, "barbell-squat", "s0");
        push(user,
                workoutExerciseUpdate(first, 0, Map.of("supersetWith", "NEXT")),
                workoutExerciseUpdate(second, 0, Map.of("supersetWith", "PREVIOUS")));
        flushAndClear();

        PushResponse response = push(user,
                workoutExerciseUpdate(second, 0, Map.of("supersetWith", "NEXT")),
                workoutExerciseUpdate(third, 0, Map.of("supersetWith", "PREVIOUS")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, second, 1));
        assertThat(findWorkoutExercise(second).getSupersetWith()).isEqualTo(SupersetPartner.PREVIOUS);
        WorkoutExercise untouched = findWorkoutExercise(third);
        assertThat(untouched.getSupersetWith()).isEqualTo(SupersetPartner.NONE);
        assertThat(untouched.getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("exerciseKey 를 바꾸면 같은 ID 로 운동을 교체하고 세트는 그대로 둔다")
    void swapExercise() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "bench-press", "V0");
        WorkoutSet set = new WorkoutSet(UUID.randomUUID(), findWorkoutExercise(exerciseId), SetType.WORKING, "V0");
        em.persist(set);
        flushAndClear();

        PushResponse response = push(user, workoutExerciseUpdate(exerciseId, 0, Map.of("exerciseKey", "barbell-squat")));
        flushAndClear();

        WorkoutExercise exercise = findWorkoutExercise(exerciseId);
        assertThat(exercise.getExerciseKey()).isEqualTo("barbell-squat");
        assertThat(exercise.getVersion()).isEqualTo(1);
        assertThat(em.find(WorkoutSet.class, set.getId())).isNotNull();
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(WORKOUT_EXERCISE, exerciseId, UPDATE, 1, Map.of("exerciseKey", "barbell-squat")));
    }

    @Test
    @DisplayName("지금과 같은 값을 보내면 반영하되 버전은 그대로다")
    void keepVersionForSameValues() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "bench-press", "V0");

        PushResponse response = push(user,
                workoutExerciseUpdate(exerciseId, 0,
                        Map.of("sortKey", "V0", "exerciseKey", "bench-press", "supersetWith", "NONE")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, exerciseId, 0));
    }

    @Test
    @DisplayName("운동을 수정해도 Workout 과 다른 운동의 버전은 그대로다")
    void keepWorkoutAndOtherExercises() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID moved = givenWorkoutExercise(user, workoutId, "bench-press", "V0");
        UUID kept = givenWorkoutExercise(user, workoutId, "barbell-squat", "k0");

        push(user, workoutExerciseUpdate(moved, 0, Map.of("sortKey", "z0")));
        flushAndClear();

        assertThat(findWorkout(workoutId).getVersion()).isEqualTo(0);
        assertThat(findWorkoutExercise(kept).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("baseVersion 이 현재 버전과 다르면 CONFLICT 로 응답하고 운동을 바꾸지 않는다")
    void conflictWhenBaseVersionIsStale() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "bench-press", "V0");
        push(user, workoutExerciseUpdate(exerciseId, 0, Map.of("sortKey", "k0")));
        flushAndClear();

        PushResponse response = push(user, workoutExerciseUpdate(exerciseId, 0, Map.of("sortKey", "z0")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, exerciseId, 1));
        assertThat(findWorkoutExercise(exerciseId).getSortKey()).isEqualTo("k0");
    }

    @Test
    @DisplayName("다른 운동이 쓰는 sortKey 로 옮기면 CONFLICT 로 응답하고 그 운동을 담는다")
    void conflictWhenSortKeyTaken() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID moved = givenWorkoutExercise(user, workoutId, "bench-press", "V0");
        UUID holder = givenWorkoutExercise(user, workoutId, "barbell-squat", "k0");

        PushResult result = push(user, workoutExerciseUpdate(moved, 0, Map.of("sortKey", "k0"))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, holder, 0));
        assertThat(findWorkoutExercise(moved).getSortKey()).isEqualTo("V0");
    }

    @Test
    @DisplayName("연결을 모르는 기기가 슈퍼셋 사이로 운동을 옮기면 CONFLICT 로 응답하고 짝인 두 운동을 담으며 옮기지 않는다")
    void conflictWhenMovedIntoSuperset() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID front = givenWorkoutExercise(user, workoutId, "bench-press", "V0");
        UUID back = givenWorkoutExercise(user, workoutId, "barbell-row", "k0");
        UUID moved = givenWorkoutExercise(user, workoutId, "barbell-squat", "s0");
        push(user,
                workoutExerciseUpdate(front, 0, Map.of("supersetWith", "NEXT")),
                workoutExerciseUpdate(back, 0, Map.of("supersetWith", "PREVIOUS")));
        flushAndClear();

        PushResult result = push(user, workoutExerciseUpdate(moved, 0, Map.of("sortKey", "d0"))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(
                new ResourceVersion(WORKOUT_EXERCISE, front, 1),
                new ResourceVersion(WORKOUT_EXERCISE, back, 1));
        WorkoutExercise unmoved = findWorkoutExercise(moved);
        assertThat(unmoved.getSortKey()).isEqualTo("s0");
        assertThat(unmoved.getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("슈퍼셋 사이로 옮기면서 같은 operation 에서 연결을 풀면 반영한다")
    void moveIntoSupersetAndUnlink() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID front = givenWorkoutExercise(user, workoutId, "bench-press", "V0");
        UUID back = givenWorkoutExercise(user, workoutId, "barbell-row", "k0");
        UUID moved = givenWorkoutExercise(user, workoutId, "barbell-squat", "s0");
        push(user,
                workoutExerciseUpdate(front, 0, Map.of("supersetWith", "NEXT")),
                workoutExerciseUpdate(back, 0, Map.of("supersetWith", "PREVIOUS")));
        flushAndClear();

        PushResult result = push(user,
                workoutExerciseUpdate(moved, 0, Map.of("sortKey", "d0")),
                workoutExerciseUpdate(front, 1, Map.of("supersetWith", "NONE")),
                workoutExerciseUpdate(back, 1, Map.of("supersetWith", "NONE"))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(findWorkoutExercise(moved).getSortKey()).isEqualTo("d0");
        assertThat(findWorkoutExercise(front).getSupersetWith()).isEqualTo(SupersetPartner.NONE);
    }

    @Test
    @DisplayName("다른 운동이 이미 있는 운동으로 교체하면 CONFLICT 로 응답하고 그 운동을 담는다")
    void conflictWhenSwappedToExistingExercise() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID existing = givenWorkoutExercise(user, workoutId, "bench-press", "V0");
        UUID swapped = givenWorkoutExercise(user, workoutId, "barbell-squat", "k0");

        PushResult result = push(user, workoutExerciseUpdate(swapped, 0, Map.of("exerciseKey", "bench-press")))
                .results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, existing, 0));
        assertThat(findWorkoutExercise(swapped).getExerciseKey()).isEqualTo("barbell-squat");
    }
}
