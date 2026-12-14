package com.liftcode.liftcode_server.sync.service.push.workout;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Workout 삭제 push 입력 검증")
class SyncPushWorkoutDeleteValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("없는 Workout 을 지우면 요청을 거부한다")
    void rejectMissingWorkout() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, workoutDelete(UUID.randomUUID(), 0)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Workout not found");
    }

    @Test
    @DisplayName("다른 사용자의 Workout 을 지우면 요청을 거부하고 그 행은 남는다")
    void rejectWorkoutOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID workoutId = givenWorkout(owner, givenProgramItem(owner, givenProgram(owner, "Owner's"), "V0"), "Push");

        assertThatThrownBy(() -> push(other, workoutDelete(workoutId, 0)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(workoutRepository.existsById(workoutId)).isTrue();
    }

    @Test
    @DisplayName("baseVersion 이 없으면 요청을 거부한다")
    void rejectMissingBaseVersion() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");
        PushChange change = new PushChange(WORKOUT, workoutId, DELETE, null, null);

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("base version");
    }

    @Test
    @DisplayName("values 가 있으면 요청을 거부한다")
    void rejectValues() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), "Push");
        PushChange change = new PushChange(WORKOUT, workoutId, DELETE, 0, Map.of("name", "Pull"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("must not have values");
    }
}
