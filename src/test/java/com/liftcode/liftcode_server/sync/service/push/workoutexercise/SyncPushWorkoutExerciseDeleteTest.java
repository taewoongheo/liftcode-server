package com.liftcode.liftcode_server.sync.service.push.workoutexercise;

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

import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("WorkoutExercise 삭제 push")
class SyncPushWorkoutExerciseDeleteTest extends SyncPushTestSupport {

    @Test
    @DisplayName("운동을 지우면 행이 사라지고, 응답과 ChangeLog 에 삭제 버전 1 을 values 없이 담는다")
    void deleteExercise() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");

        PushResponse response = push(user, workoutExerciseDelete(exerciseId, 0));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, exerciseId, 1));
        assertThat(workoutExerciseRepository.existsById(exerciseId)).isFalse();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WORKOUT_EXERCISE, exerciseId, DELETE, 1, null));
    }

    @Test
    @DisplayName("운동을 지우면 그 세트도 함께 지운다")
    void deleteSetsWithExercise() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        WorkoutSet set = new WorkoutSet(UUID.randomUUID(), findWorkoutExercise(exerciseId), null, "V0", SetType.WORKING, new WorkoutSet.Targets(8, 10, null, null));
        em.persist(set);
        flushAndClear();

        push(user, workoutExerciseDelete(exerciseId, 0));
        flushAndClear();

        assertThat(em.find(WorkoutSet.class, set.getId())).isNull();
    }

    @Test
    @DisplayName("운동 하나를 지워도 Workout 과 다른 운동은 그대로다")
    void keepWorkoutAndOtherExercises() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID deleted = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");
        UUID kept = givenWorkoutExercise(user, workoutId, "front_squat_barbell", "k0");

        push(user, workoutExerciseDelete(deleted, 0));
        flushAndClear();

        assertThat(findWorkout(workoutId).getVersion()).isEqualTo(0);
        assertThat(findWorkoutExercise(kept).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("Workout 을 지우면 운동도 함께 지우고, ChangeLog 에는 Workout 의 DELETE 만 기록한다")
    void deleteExercisesWithWorkout() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID exerciseId = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");

        PushResponse response = push(user, workoutDelete(workoutId, 0));
        flushAndClear();

        assertThat(workoutExerciseRepository.existsById(exerciseId)).isFalse();
        assertThat(loggedChanges(response)).extracting(SyncChange::resourceId).containsExactly(workoutId);
    }

    @Test
    @DisplayName("baseVersion 이 현재 버전과 다르면 CONFLICT 로 응답하고 운동을 지우지 않는다")
    void conflictWhenBaseVersionIsStale() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        push(user, workoutExerciseUpdate(exerciseId, 0, workoutExerciseUpdateValues("barbell_bench_press", "k0", SupersetPartner.NONE)));
        flushAndClear();

        PushResponse response = push(user, workoutExerciseDelete(exerciseId, 0));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, exerciseId, 1));
        assertThat(workoutExerciseRepository.existsById(exerciseId)).isTrue();
    }
}
