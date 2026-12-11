package com.liftcode.liftcode_server.sync.service.push.workout;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Workout 삭제 push")
class SyncPushWorkoutDeleteTest extends SyncPushTestSupport {

    @Test
    @DisplayName("Workout 을 지우면 행이 사라지고 응답에는 삭제 버전 1 을 담는다")
    void deleteWorkout() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");

        PushResponse response = push(user, workoutDelete(workoutId, 0));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT, workoutId, 1));
        assertThat(workoutRepository.existsById(workoutId)).isFalse();
    }

    @Test
    @DisplayName("ChangeLog 에는 삭제 버전과 values 없이 기록한다")
    void recordDeleteInChangeLog() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");

        PushResponse response = push(user, workoutDelete(workoutId, 0));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WORKOUT, workoutId, DELETE, 1, null));
    }

    @Test
    @DisplayName("Workout 을 지워도 아이템은 Workout 없는 아이템으로 남고, 아이템과 Program 의 버전은 그대로다")
    void keepItemAsRestDay() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        UUID workoutId = givenWorkout(user, itemId, "Push");

        push(user, workoutDelete(workoutId, 0));
        flushAndClear();

        assertThat(findProgramItem(itemId).getVersion()).isEqualTo(0);
        assertThat(findProgram(programId).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("Workout 을 지우면 그 운동과 세트도 함께 지운다")
    void deleteExercisesAndSetsWithWorkout() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");
        WorkoutExercise exercise = new WorkoutExercise(UUID.randomUUID(), findWorkout(workoutId), "barbell_bench_press", "V0", SupersetPartner.NONE);
        WorkoutSet set = new WorkoutSet(UUID.randomUUID(), exercise, null, "V0", SetType.WORKING, new WorkoutSet.Targets(8, 10, null, null));
        em.persist(exercise);
        em.persist(set);
        flushAndClear();

        PushResponse response = push(user, workoutDelete(workoutId, 0));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(em.find(WorkoutExercise.class, exercise.getId())).isNull();
        assertThat(em.find(WorkoutSet.class, set.getId())).isNull();
    }

    @Test
    @DisplayName("baseVersion 이 현재 버전과 다르면 CONFLICT 로 응답하고 Workout 을 지우지 않는다")
    void conflictWhenBaseVersionIsStale() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");
        push(user, workoutUpdate(workoutId, 0, Map.of("name", "Pull")));
        flushAndClear();

        PushResponse response = push(user, workoutDelete(workoutId, 0));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT, workoutId, 1));
        assertThat(workoutRepository.existsById(workoutId)).isTrue();
    }
}
