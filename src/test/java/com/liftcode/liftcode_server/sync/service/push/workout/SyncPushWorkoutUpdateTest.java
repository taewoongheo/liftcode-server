package com.liftcode.liftcode_server.sync.service.push.workout;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.Workout;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Workout 수정 push")
class SyncPushWorkoutUpdateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("이름을 바꾸면 버전 1 로 반영한다")
    void renameWorkout() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");

        PushResponse response = push(user, workoutUpdate(workoutId, 0, Map.of("name", "Pull")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT, workoutId, 1));
        Workout workout = findWorkout(workoutId);
        assertThat(workout.getName()).isEqualTo("Pull");
        assertThat(workout.getVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("ChangeLog 에는 수정 후 버전과 보낸 필드만 기록한다")
    void recordUpdateInChangeLog() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");

        PushResponse response = push(user, workoutUpdate(workoutId, 0, Map.of("name", "Pull")));
        flushAndClear();

        assertThat(loggedChanges(response))
                .containsExactly(new SyncChange(WORKOUT, workoutId, UPDATE, 1, Map.of("name", "Pull")));
    }

    @Test
    @DisplayName("Workout 을 수정해도 아이템과 Program 의 버전은 그대로다")
    void keepItemAndProgramVersions() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        UUID workoutId = givenWorkout(user, itemId, "Push");

        push(user, workoutUpdate(workoutId, 0, Map.of("name", "Pull")));
        flushAndClear();

        assertThat(findProgramItem(itemId).getVersion()).isEqualTo(0);
        assertThat(findProgram(programId).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("지금과 같은 이름을 보내면 반영하되 버전은 그대로다")
    void keepVersionForSameName() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");

        PushResponse response = push(user, workoutUpdate(workoutId, 0, Map.of("name", "Push")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT, workoutId, 0));
        assertThat(findWorkout(workoutId).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("baseVersion 이 현재 버전과 다르면 CONFLICT 로 응답하고 Workout 을 바꾸지 않는다")
    void conflictWhenBaseVersionIsStale() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");
        push(user, workoutUpdate(workoutId, 0, Map.of("name", "Pull")));
        flushAndClear();

        PushResponse response = push(user, workoutUpdate(workoutId, 0, Map.of("name", "Legs")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT, workoutId, 1));
        assertThat(findWorkout(workoutId).getName()).isEqualTo("Pull");
    }
}
