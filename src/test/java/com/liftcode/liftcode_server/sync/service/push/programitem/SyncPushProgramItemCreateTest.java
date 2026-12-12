package com.liftcode.liftcode_server.sync.service.push.programitem;

import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("ProgramItem 생성 push")
class SyncPushProgramItemCreateTest extends SyncPushTestSupport {

    @Test
    @DisplayName("Program 과 같은 operation 에서 아이템을 생성하면 모두 첫 버전(0)으로 반영된다")
    void createItemsWithProgramInOneOperation() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID firstItem = UUID.randomUUID();
        UUID secondItem = UUID.randomUUID();

        PushResponse response = push(user,
                programCreate(programId, programValues("ProgramA")),
                programItemCreate(firstItem, programId, "V0"),
                programItemCreate(secondItem, programId, "k0"));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(
                new ResourceVersion(PROGRAM, programId, 0),
                new ResourceVersion(PROGRAM_ITEM, firstItem, 0),
                new ResourceVersion(PROGRAM_ITEM, secondItem, 0));
        ProgramItem item = findProgramItem(firstItem);
        assertThat(item.getProgram().getId()).isEqualTo(programId);
        assertThat(item.getSortKey()).isEqualTo("V0");
    }

    @Test
    @DisplayName("요청에서 아이템이 Program 보다 앞에 와도 Program 을 먼저 반영하고 그 순서로 기록한다")
    void applyProgramBeforeItemWhateverRequestOrder() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        PushChange item = programItemCreate(UUID.randomUUID(), programId, "V0");
        PushChange program = programCreate(programId, programValues("ProgramA"));

        PushResponse response = push(user, item, program);
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(PROGRAM, programId, CREATE, 0, program.values()),
                new SyncChange(PROGRAM_ITEM, item.resourceId(), CREATE, 0, item.values()));
    }

    @Test
    @DisplayName("이미 있는 Program 에 아이템을 추가한다")
    void addItemToExistingProgram() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = UUID.randomUUID();

        PushResponse response = push(user, programItemCreate(itemId, programId, "V0"));
        flushAndClear();

        assertThat(response.results().get(0).resources())
                .containsExactly(new ResourceVersion(PROGRAM_ITEM, itemId, 0));
        assertThat(findProgramItem(itemId).getProgram().getId()).isEqualTo(programId);
    }

    @Test
    @DisplayName("이미 있는 내 아이템 ID 로 생성하면 CONFLICT 로 응답하고 기존 아이템은 바뀌지 않는다")
    void conflictWhenCreatingExistingItem() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = UUID.randomUUID();
        push(user, programItemCreate(itemId, programId, "V0"));
        flushAndClear();

        PushResponse response = push(user, programItemCreate(itemId, programId, "k0"));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.sequence()).isNull();
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_ITEM, itemId, 0));
        assertThat(findProgramItem(itemId).getSortKey()).isEqualTo("V0");
    }

    @Test
    @DisplayName("숫자로 보낸 sortKey 는 문자열로 기록한다")
    void recordNumericSortKeyAsString() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = UUID.randomUUID();

        PushResponse response = push(user, new PushChange(PROGRAM_ITEM, itemId, CREATE, null,
                Map.of("programId", programId.toString(), "sortKey", 123)));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(new SyncChange(PROGRAM_ITEM, itemId, CREATE, 0,
                Map.of("programId", programId.toString(), "sortKey", "123")));
        assertThat(findProgramItem(itemId).getSortKey()).isEqualTo("123");
    }

    @Test
    @DisplayName("다른 기기의 아이템이 이미 쓰는 sortKey 면 CONFLICT 로 응답하고 그 아이템을 담는다")
    void conflictWhenSortKeyTaken() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID holder = givenProgramItem(user, programId, "V0");
        UUID itemId = UUID.randomUUID();

        PushResult result = push(user, programItemCreate(itemId, programId, "V0")).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_ITEM, holder, 0));
        assertThat(programItemRepository.existsById(itemId)).isFalse();
    }

    @Test
    @DisplayName("일이 이미 14개인 Program 에 추가하면 CONFLICT 로 응답하고 저장된 아이템을 담는다")
    void conflictWhenItemLimitPassed() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        List<UUID> itemIds = new ArrayList<>();
        for (char key = 'a'; key < 'a' + 14; key++) {
            itemIds.add(givenProgramItem(user, programId, key + "0"));
        }

        PushResult result = push(user, programItemCreate(UUID.randomUUID(), programId, "u0")).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).extracting(ResourceVersion::resourceId).containsExactlyInAnyOrderElementsOf(itemIds);
    }
}
