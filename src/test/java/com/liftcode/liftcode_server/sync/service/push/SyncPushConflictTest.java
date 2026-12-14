package com.liftcode.liftcode_server.sync.service.push;

import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("다른 기기의 변경 때문에 적용할 수 없는 push")
class SyncPushConflictTest extends SyncPushTestSupport {

    @Test
    @DisplayName("충돌한 operation 은 아무것도 적용하지 않고, 앞의 operation 은 남긴다")
    void applyNothingOfConflictingOperation() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        UUID existingWorkout = givenWorkout(user, itemId, "Push");
        long logged = changeLogCount(user);
        UUID programId = UUID.randomUUID();
        UUID newItemId = UUID.randomUUID();
        UUID workoutId = UUID.randomUUID();

        PushResponse response = pushOperations(user,
                List.of(programCreate(programId, programValues("ProgramB"))),
                List.of(programItemCreate(newItemId, programId, "V0"), workoutCreate(workoutId, itemId, "Pull")));
        flushAndClear();

        assertThat(response.results()).extracting(result -> result.status()).containsExactly(APPLIED, CONFLICT);
        assertThat(response.results().get(1).resources())
                .containsExactly(new ResourceVersion(WORKOUT, existingWorkout, 0));
        assertThat(programRepository.existsById(programId)).isTrue();
        assertThat(programItemRepository.existsById(newItemId)).isFalse();
        assertThat(changeLogCount(user)).isEqualTo(logged + 1);
    }
}
