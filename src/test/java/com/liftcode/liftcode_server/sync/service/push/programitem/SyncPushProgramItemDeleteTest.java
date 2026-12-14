package com.liftcode.liftcode_server.sync.service.push.programitem;

import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ProgramItem 삭제 push")
class SyncPushProgramItemDeleteTest extends SyncPushTestSupport {

    @Test
    @DisplayName("반영되면 아이템을 지우고 APPLIED 결과에 다음 버전을 담아 응답한다")
    void deleteItemAndReturnNextVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");

        PushResponse response = push(user, programItemDelete(itemId, 0));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_ITEM, itemId, 1));
        assertThat(programItemRepository.findById(itemId)).isEmpty();
    }

    @Test
    @DisplayName("change log 에 값 없이 DELETE 를 다음 버전으로 기록한다")
    void logDeleteWithoutValues() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");

        PushResponse response = push(user, programItemDelete(itemId, 0));
        flushAndClear();

        assertThat(loggedChanges(response))
                .containsExactly(new SyncChange(PROGRAM_ITEM, itemId, DELETE, 1, null));
    }

    @Test
    @DisplayName("아이템 하나를 지워도 Program 과 다른 아이템은 그대로다")
    void keepProgramAndOtherItems() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID deleted = givenProgramItem(user, programId, "V0");
        UUID kept = givenProgramItem(user, programId, "k0");

        push(user, programItemDelete(deleted, 0));
        flushAndClear();

        assertThat(findProgram(programId).getVersion()).isEqualTo(0);
        ProgramItem item = findProgramItem(kept);
        assertThat(item.getSortKey()).isEqualTo("k0");
        assertThat(item.getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("아이템을 지우면 그 Workout 도 함께 지우고, change log 에는 아이템의 DELETE 만 기록한다")
    void deleteWorkoutWithItem() {
        User user = newUser();
        UUID itemId = givenProgramItem(user, givenProgram(user, "ProgramA"), "V0");
        UUID workoutId = givenWorkout(user, itemId, "Push");

        PushResponse response = push(user, programItemDelete(itemId, 0));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(workoutRepository.existsById(workoutId)).isFalse();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(PROGRAM_ITEM, itemId, DELETE, 1, null));
    }

    @Test
    @DisplayName("같은 operation 에서 앞서 지운 아이템의 sortKey 로 새 아이템을 만들 수 있다")
    void reuseSortKeyOfItemDeletedEarlierInOperation() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID deleted = givenProgramItem(user, programId, "V0");
        UUID created = UUID.randomUUID();

        PushResponse response = push(user,
                programItemDelete(deleted, 0),
                programItemCreate(created, programId, "V0"));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(programItemRepository.findById(deleted)).isEmpty();
        assertThat(findProgramItem(created).getSortKey()).isEqualTo("V0");
    }

    @Test
    @DisplayName("baseVersion 이 현재 버전과 다르면 CONFLICT 로 응답하고 아이템을 지우지 않는다")
    void conflictWhenBaseVersionIsStale() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        push(user, programItemUpdate(itemId, 0, Map.of("sortKey", "k0")));
        flushAndClear();

        PushResponse response = push(user, programItemDelete(itemId, 0));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_ITEM, itemId, 1));
        assertThat(programItemRepository.findById(itemId)).isPresent();
    }
}
