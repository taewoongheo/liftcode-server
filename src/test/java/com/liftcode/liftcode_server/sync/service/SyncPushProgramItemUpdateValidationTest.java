package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ProgramItem 수정 push 입력 검증")
class SyncPushProgramItemUpdateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("같은 Program 의 다른 아이템이 쓰는 sortKey 로 옮기면 요청을 거부하고 행은 바뀌지 않는다")
    void rejectSortKeyUsedByAnotherItem() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID first = givenProgramItem(user, programId, "V0");
        givenProgramItem(user, programId, "k0");

        assertThatThrownBy(() -> push(user, programItemUpdate(first, 0, Map.of("sortKey", "k0"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Sort key already used");

        ProgramItem item = findProgramItem(first);
        assertThat(item.getSortKey()).isEqualTo("V0");
        assertThat(item.getVersion()).isEqualTo(0);
    }

    @Test
    @DisplayName("없는 아이템을 수정하면 요청을 거부한다")
    void rejectMissingItem() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, programItemUpdate(UUID.randomUUID(), 0, Map.of("sortKey", "k0"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Program item not found");
    }

    @Test
    @DisplayName("다른 사용자의 아이템을 수정하면 요청을 거부하고 그 행은 바뀌지 않는다")
    void rejectItemOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID programId = givenProgram(owner, "Owner's");
        UUID itemId = givenProgramItem(owner, programId, "V0");

        assertThatThrownBy(() -> push(other, programItemUpdate(itemId, 0, Map.of("sortKey", "k0"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(findProgramItem(itemId).getSortKey()).isEqualTo("V0");
    }

    @Test
    @DisplayName("baseVersion 이 없으면 요청을 거부한다")
    void rejectMissingBaseVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        PushChange change = new PushChange(PROGRAM_ITEM, itemId, UPDATE, null, Map.of("sortKey", "k0"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("programId 를 보내면 다른 Program 으로 옮길 수 없어 요청을 거부한다")
    void rejectProgramId() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID otherProgramId = givenProgram(user, "ProgramB");
        UUID itemId = givenProgramItem(user, programId, "V0");

        assertThatThrownBy(() -> push(user,
                programItemUpdate(itemId, 0, Map.of("programId", otherProgramId.toString()))))
                .isInstanceOf(InvalidRequestException.class);

        assertThat(findProgramItem(itemId).getProgram().getId()).isEqualTo(programId);
    }

    @Test
    @DisplayName("values 가 비어 있으면 요청을 거부한다")
    void rejectEmptyValues() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");

        assertThatThrownBy(() -> push(user, programItemUpdate(itemId, 0, Map.of())))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("sortKey 를 null 로 보내면 요청을 거부한다")
    void rejectNullSortKey() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        Map<String, Object> values = new HashMap<>();
        values.put("sortKey", null);

        assertThatThrownBy(() -> push(user, programItemUpdate(itemId, 0, values)))
                .isInstanceOf(InvalidRequestException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"V", "00", "V00", "V!"})
    @DisplayName("sortKey 가 정규 fractional index 가 아니면 요청을 거부한다")
    void rejectNonCanonicalSortKey(String sortKey) {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");

        assertThatThrownBy(() -> push(user, programItemUpdate(itemId, 0, Map.of("sortKey", sortKey))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("canonical fractional index");
    }
}
