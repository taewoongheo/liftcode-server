package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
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
        UUID exerciseId = WorkoutExercise.idOf(workoutId, "bench-press");

        PushResponse response = push(user,
                workoutExerciseCreate(workoutId, "bench-press", "V0"),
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
    @DisplayName("ChangeLog 에는 버전 0 과 저장한 값을 기록한다")
    void recordCreateInChangeLog() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID exerciseId = WorkoutExercise.idOf(workoutId, "bench-press");
        Map<String, Object> values = workoutExerciseValues(workoutId, "bench-press", "V0", true);

        PushResponse response = push(user,
                new PushChange(WORKOUT_EXERCISE, exerciseId, CREATE, null, values));
        flushAndClear();

        assertThat(loggedChanges(response))
                .containsExactly(new SyncChange(WORKOUT_EXERCISE, exerciseId, CREATE, 0, values));
        assertThat(findWorkoutExercise(exerciseId).isSupersetWithNext()).isTrue();
    }

    @Test
    @DisplayName("운동을 추가해도 Workout 의 버전은 그대로다")
    void keepWorkoutVersion() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");

        push(user, workoutExerciseCreate(workoutId, "bench-press", "V0"));
        flushAndClear();

        assertThat(findWorkout(workoutId).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("다른 기기가 같은 Workout 에 같은 운동을 이미 추가했으면 그 ID 의 CONFLICT 로 응답하고 기존 운동을 유지한다")
    void conflictWhenSameExerciseExists() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID exerciseId = givenWorkoutExercise(user, workoutId, "bench-press", "V0");

        PushResponse response = push(user, workoutExerciseCreate(workoutId, "bench-press", "k0"));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_EXERCISE, exerciseId, 0));
        assertThat(findWorkoutExercise(exerciseId).getSortKey()).isEqualTo("V0");
    }

    @Test
    @DisplayName("같은 운동이라도 다른 Workout 에는 각자 다른 ID 로 추가한다")
    void addSameExerciseToAnotherWorkout() {
        User user = newUser();
        UUID first = givenWorkout(user, "Push");
        UUID second = givenWorkout(user, "Pull");

        push(user, workoutExerciseCreate(first, "bench-press", "V0"));
        PushResponse response = push(user, workoutExerciseCreate(second, "bench-press", "V0"));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findWorkoutExercise(WorkoutExercise.idOf(first, "bench-press")).getWorkout().getId()).isEqualTo(first);
        assertThat(findWorkoutExercise(WorkoutExercise.idOf(second, "bench-press")).getWorkout().getId()).isEqualTo(second);
    }
}
