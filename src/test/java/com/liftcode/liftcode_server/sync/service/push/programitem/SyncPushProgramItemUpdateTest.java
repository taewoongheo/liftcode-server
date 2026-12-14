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

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ProgramItem 수정 push")
class SyncPushProgramItemUpdateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("sortKey 를 바꾸면 APPLIED 결과에 다음 버전(1)을 담아 응답하고 아이템 위치가 바뀐다")
    void moveItemToNewSortKey() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");

        PushResponse response = push(user, programItemUpdate(itemId, 0, Map.of("sortKey", "k0")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_ITEM, itemId, 1));
        ProgramItem item = findProgramItem(itemId);
        assertThat(item.getSortKey()).isEqualTo("k0");
        assertThat(item.getVersion()).isEqualTo(1);
        assertThat(item.getProgram().getId()).isEqualTo(programId);
    }

    @Test
    @DisplayName("ChangeLog 에는 수정 후 버전과 클라이언트가 보낸 값이 저장된다")
    void recordUpdateInChangeLog() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");

        PushResponse response = push(user, programItemUpdate(itemId, 0, Map.of("sortKey", "k0")));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(PROGRAM_ITEM, itemId, UPDATE, 1, Map.of("sortKey", "k0")));
    }

    @Test
    @DisplayName("아이템을 옮겨도 Program 의 버전은 그대로다")
    void keepProgramVersionWhenItemMoves() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");

        push(user, programItemUpdate(itemId, 0, Map.of("sortKey", "k0")));
        flushAndClear();

        assertThat(findProgram(programId).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("지금과 같은 sortKey 를 보내면 자기 키라 거부하지 않고, 바뀐 필드가 없어 버전도 그대로다")
    void acceptCurrentSortKeyWithoutNewVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");

        PushResponse response = push(user, programItemUpdate(itemId, 0, Map.of("sortKey", "V0")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_ITEM, itemId, 0));
        assertThat(findProgramItem(itemId).getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("같은 operation 에서 앞선 변경이 비운 sortKey 로는 다른 아이템을 옮길 수 있다")
    void moveIntoSortKeyFreedEarlierInOperation() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID first = givenProgramItem(user, programId, "V0");
        UUID second = givenProgramItem(user, programId, "k0");

        PushResponse response = push(user,
                programItemUpdate(second, 0, Map.of("sortKey", "t0")),
                programItemUpdate(first, 0, Map.of("sortKey", "k0")));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findProgramItem(first).getSortKey()).isEqualTo("k0");
        assertThat(findProgramItem(second).getSortKey()).isEqualTo("t0");
    }

    @Test
    @DisplayName("baseVersion 이 현재 버전과 다르면 CONFLICT 로 응답하고 현재 버전을 돌려주며 행은 바뀌지 않는다")
    void conflictWhenBaseVersionIsStale() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        push(user, programItemUpdate(itemId, 0, Map.of("sortKey", "k0")));
        flushAndClear();

        PushResponse response = push(user, programItemUpdate(itemId, 0, Map.of("sortKey", "t0")));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.sequence()).isNull();
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_ITEM, itemId, 1));
        ProgramItem item = findProgramItem(itemId);
        assertThat(item.getSortKey()).isEqualTo("k0");
        assertThat(item.getVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("숫자로 보낸 sortKey 는 문자열로 기록한다")
    void recordNumericSortKeyAsString() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "a0");

        PushResponse response = push(user, programItemUpdate(itemId, 0, Map.of("sortKey", 123)));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(PROGRAM_ITEM, itemId, UPDATE, 1, Map.of("sortKey", "123")));
    }

    @Test
    @DisplayName("다른 아이템이 쓰는 sortKey 로 옮기면 CONFLICT 로 응답하고 그 아이템을 담으며 행은 바뀌지 않는다")
    void conflictWhenSortKeyTaken() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID first = givenProgramItem(user, programId, "V0");
        UUID holder = givenProgramItem(user, programId, "k0");

        PushResult result = push(user, programItemUpdate(first, 0, Map.of("sortKey", "k0"))).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_ITEM, holder, 0));
        ProgramItem item = findProgramItem(first);
        assertThat(item.getSortKey()).isEqualTo("V0");
        assertThat(item.getVersion()).isEqualTo(0);
    }
}
