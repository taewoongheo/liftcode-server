package com.liftcode.liftcode_server.sync.service.push.workoutexercise;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("WorkoutExercise 생성 push")
class SyncPushWorkoutExerciseCreateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("Program, 아이템, Workout, 운동을 거꾸로 보내도 부모부터 적용하고 그 순서로 기록한다")
    void applyParentsFirst() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID workoutId = UUID.randomUUID();
        UUID exerciseId = UUID.randomUUID();

        PushResponse response = push(user,
                workoutExerciseCreate(exerciseId, workoutId, "barbell_bench_press", "V0"),
                workoutCreate(workoutId, itemId, "Push"),
                programItemCreate(itemId, programId, "V0"),
                programCreate(programId, programValues("ProgramA")));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findWorkoutExercise(exerciseId).getWorkout().getId()).isEqualTo(workoutId);
        assertThat(loggedChanges(response))
                .extracting(SyncChange::resourceType)
                .containsExactly(PROGRAM, PROGRAM_ITEM, WORKOUT, WORKOUT_EXERCISE);
    }

    @Test
    @DisplayName("슈퍼셋으로 연결한 두 운동을 함께 추가하면 ChangeLog 에 버전 0 과 저장한 값을 기록한다")
    void recordCreateInChangeLog() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID front = UUID.randomUUID();
        UUID back = UUID.randomUUID();
        Map<String, Object> frontValues = workoutExerciseValues(workoutId, "barbell_bench_press", "V0", SupersetPartner.NEXT);
        Map<String, Object> backValues = workoutExerciseValues(workoutId, "bent_over_row_barbell", "k0", SupersetPartner.PREVIOUS);

        PushResponse response = push(user,
                new PushChange(WORKOUT_EXERCISE, front, CREATE, null, frontValues),
                new PushChange(WORKOUT_EXERCISE, back, CREATE, null, backValues));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(WORKOUT_EXERCISE, front, CREATE, 0, frontValues),
                new SyncChange(WORKOUT_EXERCISE, back, CREATE, 0, backValues));
        assertThat(findWorkoutExercise(front).getSupersetWith()).isEqualTo(SupersetPartner.NEXT);
        assertThat(findWorkoutExercise(back).getSupersetWith()).isEqualTo(SupersetPartner.PREVIOUS);
    }

    @Test
    @DisplayName("운동을 추가해도 Workout 의 버전은 그대로다")
    void keepWorkoutVersion() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");

        push(user, workoutExerciseCreate(UUID.randomUUID(), workoutId, "barbell_bench_press", "V0"));
        flushAndClear();

        assertThat(findWorkout(workoutId).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("다른 기기가 같은 Workout 에 같은 운동을 먼저 추가했으면 CONFLICT 로 응답하고 그 운동을 담는다")
    void conflictWhenSameExerciseAdded() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID first = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");
        UUID second = UUID.randomUUID();

        PushResult result = push(user, workoutExerciseCreate(second, workoutId, "barbell_bench_press", "k0")).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, first, 0));
        assertThat(workoutExerciseRepository.existsById(second)).isFalse();
    }

    @Test
    @DisplayName("다른 운동이 이미 쓰는 sortKey 면 CONFLICT 로 응답하고 그 운동을 담는다")
    void conflictWhenSortKeyTaken() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID holder = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");
        UUID exerciseId = UUID.randomUUID();

        PushResult result = push(user, workoutExerciseCreate(exerciseId, workoutId, "front_squat_barbell", "V0")).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, holder, 0));
        assertThat(workoutExerciseRepository.existsById(exerciseId)).isFalse();
    }

    @Test
    @DisplayName("이미 있는 운동 ID 로 만들면 CONFLICT 로 응답하고 기존 운동을 유지한다")
    void conflictWhenIdExists() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID exerciseId = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");

        PushResponse response = push(user, workoutExerciseCreate(exerciseId, workoutId, "front_squat_barbell", "k0"));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, exerciseId, 0));
        assertThat(findWorkoutExercise(exerciseId).getExerciseKey()).isEqualTo("barbell_bench_press");
    }

    @Test
    @DisplayName("운동이 이미 20개인 Workout 에 추가하면 CONFLICT 로 응답하고 저장된 운동을 담는다")
    void conflictWhenExerciseLimitPassed() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        List<String> exerciseKeys = List.of(
                "arnold_press_dumbbell", "around_the_world", "back_extension_machine", "ball_slams",
                "barbell_bench_press", "bench_press_cable", "bench_press_dumbbell", "bench_press_smith_machine",
                "bench_press_close_grip_barbell", "bench_press_wide_grip_barbell", "bent_over_one_arm_row_dumbbell",
                "bent_over_row_band", "bent_over_row_barbell", "bent_over_row_dumbbell", "deadlift_barbell",
                "deadlift_dumbbell", "front_squat_barbell", "box_squat_barbell", "hack_squat", "pendlay_row_barbell");
        List<UUID> exerciseIds = new ArrayList<>();
        for (int i = 0; i < exerciseKeys.size(); i++) {
            exerciseIds.add(givenWorkoutExercise(user, workoutId, exerciseKeys.get(i), (char) ('a' + i) + "0"));
        }

        PushResult result = push(user, workoutExerciseCreate(UUID.randomUUID(), workoutId, "plank", "u0"))
                .results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).extracting(ResourceVersion::resourceId)
                .containsExactlyInAnyOrderElementsOf(exerciseIds);
    }
}
