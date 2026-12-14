package com.liftcode.liftcode_server.sync.service.push.workout;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.Workout;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Workout 수정 push 입력 검증")
class SyncPushWorkoutUpdateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("없는 Workout 을 수정하면 요청을 거부한다")
    void rejectMissingWorkout() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, workoutUpdate(UUID.randomUUID(), 0, Map.of("name", "Pull"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Workout not found");
    }

    @Test
    @DisplayName("다른 사용자의 Workout 을 수정하면 요청을 거부하고 그 행은 바뀌지 않는다")
    void rejectWorkoutOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID workoutId = givenWorkout(owner, givenProgramItem(owner, givenProgram(owner, "Owner's"), "V0"), "Push");

        assertThatThrownBy(() -> push(other, workoutUpdate(workoutId, 0, Map.of("name", "Pull"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(findWorkout(workoutId).getName()).isEqualTo("Push");
    }

    @Test
    @DisplayName("baseVersion 이 없으면 요청을 거부한다")
    void rejectMissingBaseVersion() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");
        PushChange change = new PushChange(WORKOUT, workoutId, UPDATE, null, Map.of("name", "Pull"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("base version");
    }

    @Test
    @DisplayName("programItemId 를 보내면 다른 아이템으로 옮길 수 없어 요청을 거부한다")
    void rejectProgramItemId() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        UUID otherItem = givenProgramItem(user, programId, "k0");
        UUID workoutId = givenWorkout(user, itemId, "Push");

        assertThatThrownBy(() -> push(user,
                workoutUpdate(workoutId, 0, Map.of("programItemId", otherItem.toString()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("programItemId");

        assertThat(findWorkout(workoutId).getProgramItem().getId()).isEqualTo(itemId);
    }

    @Test
    @DisplayName("values 가 비어 있으면 요청을 거부한다")
    void rejectEmptyValues() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");

        assertThatThrownBy(() -> push(user, workoutUpdate(workoutId, 0, Map.of())))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("name 을 null 로 보내면 요청을 거부한다")
    void rejectNullName() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");
        Map<String, Object> values = new HashMap<>();
        values.put("name", null);

        assertThatThrownBy(() -> push(user, workoutUpdate(workoutId, 0, values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    @DisplayName("이름이 비어 있거나 공백뿐이면 요청을 거부한다")
    void rejectBlankName(String name) {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");

        assertThatThrownBy(() -> push(user, workoutUpdate(workoutId, 0, Map.of("name", name))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }

    @Test
    @DisplayName("이름이 앞뒤 공백을 빼고 40자를 넘으면 요청을 거부한다")
    void rejectTooLongName() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");
        String name = "가".repeat(Workout.MAX_NAME_LENGTH + 1);

        assertThatThrownBy(() -> push(user, workoutUpdate(workoutId, 0, Map.of("name", name))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("name");
    }
}
