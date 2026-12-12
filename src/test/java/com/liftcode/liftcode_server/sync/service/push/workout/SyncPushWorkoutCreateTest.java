package com.liftcode.liftcode_server.sync.service.push.workout;

import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.Workout;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Workout 생성 push")
class SyncPushWorkoutCreateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("요청에서 Workout 이 Program 과 아이템보다 앞에 와도 Program, 아이템, Workout 순서로 반영한다")
    void applyWorkoutAfterItsItemWhateverRequestOrder() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID workoutId = UUID.randomUUID();

        PushResponse response = push(user,
                workoutCreate(workoutId, itemId, "Push"),
                programItemCreate(itemId, programId, "V0"),
                programCreate(programId, programValues("ProgramA")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(
                new ResourceVersion(PROGRAM, programId, 0),
                new ResourceVersion(PROGRAM_ITEM, itemId, 0),
                new ResourceVersion(WORKOUT, workoutId, 0));
        Workout workout = findWorkout(workoutId);
        assertThat(workout.getProgramItem().getId()).isEqualTo(itemId);
        assertThat(workout.getUser().getId()).isEqualTo(user.getId());
        assertThat(workout.getName()).isEqualTo("Push");
    }

    @Test
    @DisplayName("ChangeLog 에는 생성 버전과 programItemId, name 을 반영한 순서로 기록한다")
    void recordCreateInChangeLog() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        PushChange program = programCreate(programId, programValues("ProgramA"));
        PushChange item = programItemCreate(UUID.randomUUID(), programId, "V0");
        PushChange workout = workoutCreate(UUID.randomUUID(), item.resourceId(), "Push");

        PushResponse response = push(user, workout, item, program);
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(PROGRAM, programId, CREATE, 0, program.values()),
                new SyncChange(PROGRAM_ITEM, item.resourceId(), CREATE, 0, item.values()),
                new SyncChange(WORKOUT, workout.resourceId(), CREATE, 0, workout.values()));
    }

    @Test
    @DisplayName("이미 있는 아이템에 Workout 을 추가해도 아이템과 Program 의 버전은 그대로다")
    void addWorkoutToExistingItem() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        UUID workoutId = UUID.randomUUID();

        PushResponse response = push(user, workoutCreate(workoutId, itemId, "Push"));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT, workoutId, 0));
        assertThat(findProgramItem(itemId).getVersion()).isEqualTo(0);
        assertThat(findProgram(programId).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("이름은 앞뒤 공백을 빼고 40자까지 받고, 앞뒤 공백 없이 저장한다")
    void acceptNameOfMaxLength() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        UUID workoutId = UUID.randomUUID();
        String name = "  " + "가".repeat(Workout.MAX_NAME_LENGTH) + "  ";

        PushResponse response = push(user, workoutCreate(workoutId, itemId, name));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findWorkout(workoutId).getName()).isEqualTo("가".repeat(Workout.MAX_NAME_LENGTH));
    }

    @Test
    @DisplayName("이름 앞뒤의 공백이 컬럼 길이보다 많아도 앞뒤 공백을 뺀 이름을 저장하고 기록한다")
    void storeNameWithoutLongSurroundingSpaces() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        UUID workoutId = UUID.randomUUID();

        PushResponse response = push(user, workoutCreate(workoutId, itemId, " ".repeat(300) + "Push" + " ".repeat(300)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findWorkout(workoutId).getName()).isEqualTo("Push");
        assertThat(loggedChanges(response).get(0).values()).containsEntry("name", "Push");
    }

    @Test
    @DisplayName("이미 있는 Workout ID 로 다시 생성하면 CONFLICT 로 응답하고 기존 Workout 을 유지한다")
    void conflictWhenWorkoutExists() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        UUID workoutId = UUID.randomUUID();
        push(user, workoutCreate(workoutId, itemId, "Push"));
        flushAndClear();
        UUID otherItem = givenProgramItem(user, programId, "k0");

        PushResponse response = push(user, workoutCreate(workoutId, otherItem, "Pull"));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.sequence()).isNull();
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT, workoutId, 0));
        Workout workout = findWorkout(workoutId);
        assertThat(workout.getProgramItem().getId()).isEqualTo(itemId);
        assertThat(workout.getName()).isEqualTo("Push");
    }

    @Test
    @DisplayName("다른 기기가 먼저 같은 아이템에 Workout 을 만들었으면 CONFLICT 로 응답하고 그 Workout 을 담는다")
    void conflictWhenItemHasWorkout() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        UUID existing = givenWorkout(user, itemId, "Push");
        UUID workoutId = UUID.randomUUID();

        PushResult result = push(user, workoutCreate(workoutId, itemId, "Pull")).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT, existing, 0));
        assertThat(workoutRepository.existsById(workoutId)).isFalse();
    }

    @Test
    @DisplayName("아이템의 Workout 을 지우고 같은 operation 에서 새 Workout 을 만들면 반영한다")
    void replaceWorkoutOfItem() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        UUID existing = givenWorkout(user, itemId, "Push");
        UUID workoutId = UUID.randomUUID();

        PushResult result = push(user,
                workoutDelete(existing, 0),
                workoutCreate(workoutId, itemId, "Pull")).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(workoutRepository.existsById(existing)).isFalse();
        assertThat(findWorkout(workoutId).getName()).isEqualTo("Pull");
    }
}
