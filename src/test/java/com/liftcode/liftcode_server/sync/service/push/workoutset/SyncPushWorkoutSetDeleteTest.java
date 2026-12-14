package com.liftcode.liftcode_server.sync.service.push.workoutset;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SET;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("WorkoutSet 삭제 push")
class SyncPushWorkoutSetDeleteTest extends SyncPushTestSupport {

    @Test
    @DisplayName("그룹의 첫 세트를 지우면 그룹 세트도 지워지고, ChangeLog 에는 첫 세트의 DELETE 만 남는다")
    void deleteGroup() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID drop = givenWorkoutSet(user, exerciseId, null, "V0", SetType.DROP);
        UUID dropChild = givenWorkoutSet(user, exerciseId, drop, "k0", SetType.DROP);
        UUID other = givenWorkoutSet(user, exerciseId, "u0");

        PushResponse response = push(user, workoutSetDelete(drop, 0));
        flushAndClear();

        assertThat(workoutSetRepository.findById(drop)).isEmpty();
        assertThat(workoutSetRepository.findById(dropChild)).isEmpty();
        assertThat(findWorkoutSet(other).getVersion()).isZero();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WORKOUT_SET, drop, DELETE, 1, null));
    }

    @Test
    @DisplayName("운동을 지우면 그 운동의 세트도 지워진다")
    void deleteExerciseDeletesSets() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID setId = givenWorkoutSet(user, exerciseId, "V0");

        push(user, workoutExerciseDelete(exerciseId, 0));
        flushAndClear();

        assertThat(workoutSetRepository.findById(setId)).isEmpty();
    }
}
