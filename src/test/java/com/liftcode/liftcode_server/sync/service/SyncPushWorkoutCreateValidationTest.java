package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.Workout;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Workout 생성 push 입력 검증")
class SyncPushWorkoutCreateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("아이템이 없으면 요청을 거부한다")
    void rejectMissingItem() {
        User user = newUser();
        UUID workoutId = UUID.randomUUID();

        assertThatThrownBy(() -> push(user, workoutCreate(workoutId, UUID.randomUUID(), "Push")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Program item not found");

        assertThat(workoutRepository.existsById(workoutId)).isFalse();
    }

    @Test
    @DisplayName("다른 사용자의 아이템에 Workout 을 만들면 요청을 거부한다")
    void rejectItemOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID itemId = givenProgramItem(owner, givenProgram(owner, "Owner's"), "V0");
        UUID workoutId = UUID.randomUUID();

        assertThatThrownBy(() -> push(other, workoutCreate(workoutId, itemId, "Push")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("another user");

        assertThat(workoutRepository.existsById(workoutId)).isFalse();
    }

    @Test
    @DisplayName("다른 사용자의 Workout ID 로 생성하면 요청을 거부한다")
    void rejectWorkoutOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID workoutId = givenWorkout(owner, givenProgramItem(owner, givenProgram(owner, "Owner's"), "V0"), "Push");
        UUID otherItem = givenProgramItem(other, givenProgram(other, "Other's"), "V0");

        assertThatThrownBy(() -> push(other, workoutCreate(workoutId, otherItem, "Pull")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("another user");
    }

    @Test
    @DisplayName("이미 Workout 이 있는 아이템이면 요청을 거부한다")
    void rejectItemWithWorkout() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        givenWorkout(user, itemId, "Push");
        UUID workoutId = UUID.randomUUID();

        assertThatThrownBy(() -> push(user, workoutCreate(workoutId, itemId, "Pull")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("already has a workout");

        assertThat(workoutRepository.existsById(workoutId)).isFalse();
    }

    @Test
    @DisplayName("한 operation 에서 같은 아이템에 Workout 을 두 개 만들면 요청 전체를 거부한다")
    void rejectTwoWorkoutsForItemInOperation() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        assertThatThrownBy(() -> push(user,
                programCreate(programId, programValues("ProgramA")),
                programItemCreate(itemId, programId, "V0"),
                workoutCreate(first, itemId, "Push"),
                workoutCreate(second, itemId, "Pull")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("already has a workout");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("이름이 비어 있거나 공백뿐이면 요청을 거부한다")
    void rejectBlankName(String name) {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");

        assertThatThrownBy(() -> push(user, workoutCreate(UUID.randomUUID(), itemId, name)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("이름이 앞뒤 공백을 빼고 40자를 넘으면 요청을 거부한다")
    void rejectTooLongName() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        String name = "가".repeat(Workout.MAX_NAME_LENGTH + 1);

        assertThatThrownBy(() -> push(user, workoutCreate(UUID.randomUUID(), itemId, name)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("programItemId 가 없으면 요청을 거부한다")
    void rejectMissingProgramItemId() {
        User user = newUser();
        PushChange change = new PushChange(WORKOUT, UUID.randomUUID(), CREATE, null, Map.of("name", "Push"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("programItemId");
    }

    @Test
    @DisplayName("values 에 exerciseList 처럼 따로 동기화하는 키가 있으면 요청을 거부한다")
    void rejectExerciseList() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        PushChange change = new PushChange(WORKOUT, UUID.randomUUID(), CREATE, null, Map.of(
                "programItemId", itemId.toString(), "name", "Push", "exerciseList", List.of()));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("exerciseList");
    }

    @Test
    @DisplayName("생성에 baseVersion 이 있으면 요청을 거부한다")
    void rejectBaseVersion() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        PushChange change = new PushChange(WORKOUT, UUID.randomUUID(), CREATE, 0, workoutValues(itemId, "Push"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("base version");
    }

    @ParameterizedTest
    @EnumSource(names = {"UPDATE", "DELETE"})
    @DisplayName("아직 지원하지 않는 UPDATE 와 DELETE 는 요청을 거부한다")
    void rejectUnsupportedChange(SyncChangeKind changeKind) {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        UUID workoutId = givenWorkout(user, itemId, "Push");
        PushChange change = new PushChange(WORKOUT, workoutId, changeKind, 0, null);

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unsupported change");
    }
}
