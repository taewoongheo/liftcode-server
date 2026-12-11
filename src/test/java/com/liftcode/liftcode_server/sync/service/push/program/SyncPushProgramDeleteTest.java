package com.liftcode.liftcode_server.sync.service.push.program;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushRequest;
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

import java.util.List;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Program 삭제 push")
class SyncPushProgramDeleteTest extends SyncPushTestSupport {

    @Test
    @DisplayName("반영되면 Program 을 지우고 APPLIED 결과에 다음 버전을 담아 응답한다")
    void deleteProgramAndReturnNextVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");

        PushResponse response = push(user, programDelete(programId, 0));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM, programId, 1));
        assertThat(programRepository.findById(programId)).isEmpty();
    }

    @Test
    @DisplayName("change log 에 값 없이 DELETE 를 다음 버전으로 기록한다")
    void logDeleteWithoutValues() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");

        PushResponse response = push(user, programDelete(programId, 0));
        flushAndClear();

        assertThat(loggedChanges(response))
                .containsExactly(new SyncChange(PROGRAM, programId, DELETE, 1, null));
    }

    @Test
    @DisplayName("아이템이 있는 Program 을 지우면 아이템도 함께 지우고, change log 에는 Program 의 DELETE 만 기록한다")
    void deleteItemsWithProgram() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID first = givenProgramItem(user, programId, "V0");
        UUID second = givenProgramItem(user, programId, "k0");

        PushResponse response = push(user, programDelete(programId, 0));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(programItemRepository.findAllById(List.of(first, second))).isEmpty();
        assertThat(loggedChanges(response))
                .containsExactly(new SyncChange(PROGRAM, programId, DELETE, 1, null));
    }

    @Test
    @DisplayName("Program 을 지우면 아이템의 Workout 과 그 운동, 세트까지 함께 지우고, change log 에는 Program 의 DELETE 만 기록한다")
    void deleteWorkoutTreeWithProgram() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID workoutId = givenWorkout(user, givenProgramItem(user, programId, "V0"), "Push");
        WorkoutExercise exercise = new WorkoutExercise(UUID.randomUUID(), findWorkout(workoutId), "barbell_bench_press", "V0", SupersetPartner.NONE);
        WorkoutSet set = new WorkoutSet(UUID.randomUUID(), exercise, null, "V0", SetType.WORKING, new WorkoutSet.Targets(8, 10, null, null));
        em.persist(exercise);
        em.persist(set);
        flushAndClear();

        PushResponse response = push(user, programDelete(programId, 0));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(workoutRepository.existsById(workoutId)).isFalse();
        assertThat(em.find(WorkoutExercise.class, exercise.getId())).isNull();
        assertThat(em.find(WorkoutSet.class, set.getId())).isNull();
        assertThat(loggedChanges(response))
                .containsExactly(new SyncChange(PROGRAM, programId, DELETE, 1, null));
    }

    @Test
    @DisplayName("baseVersion 이 현재 버전과 다르면 CONFLICT 로 응답하고 Program 을 지우지 않는다")
    void conflictWhenBaseVersionIsStale() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        push(user, programUpdate(programId, 0, programValues("Renamed")));
        flushAndClear();

        PushResponse response = push(user, programDelete(programId, 0));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM, programId, 1));
        assertThat(findProgram(programId).getName()).isEqualTo("Renamed");
        assertThat(changeLogCount(user)).isEqualTo(2);
    }

    @Test
    @DisplayName("다른 사용자의 Program 은 지우지 않고 요청을 거부한다")
    void rejectDeletingResourceOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID programId = givenProgram(owner, "Owner's");

        assertThatThrownBy(() -> push(other, programDelete(programId, 0)))
                .isInstanceOf(InvalidRequestException.class);

        assertThat(programRepository.findById(programId)).isPresent();
    }

    @Test
    @DisplayName("같은 삭제 operation 을 다시 보내면 처음과 같은 결과를 돌려주고 한 번만 기록한다")
    void applyRetriedDeleteOnce() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        PushRequest request = pushRequest(programDelete(programId, 0));

        PushResponse first = syncService.push(user.getId(), request);
        flushAndClear();
        PushResponse retry = syncService.push(user.getId(), request);
        flushAndClear();

        assertThat(retry.results()).isEqualTo(first.results());
        assertThat(changeLogCount(user)).isEqualTo(2);
    }

    @Test
    @DisplayName("이미 삭제된 Program 을 새 operation 으로 다시 지우면 요청을 거부한다")
    void rejectDeletingDeletedProgram() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        push(user, programDelete(programId, 0));
        flushAndClear();

        assertThatThrownBy(() -> push(user, programDelete(programId, 1)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Program not found");
    }

    @Test
    @DisplayName("이미 삭제된 Program 을 수정하면 요청을 거부한다")
    void rejectUpdatingDeletedProgram() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        push(user, programDelete(programId, 0));
        flushAndClear();

        assertThatThrownBy(() -> push(user, programUpdate(programId, 1, programValues("Renamed"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Program not found");
    }
}
