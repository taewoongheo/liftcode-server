package com.liftcode.liftcode_server.sync.service.push.programitem;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ProgramItem 삭제 push 검증")
class SyncPushProgramItemDeleteValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("없는 아이템을 지우면 요청을 거부한다")
    void rejectMissingItem() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, programItemDelete(UUID.randomUUID(), 0)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Program item not found");
    }

    @Test
    @DisplayName("다른 사용자의 아이템을 지우면 요청을 거부하고 아이템은 남는다")
    void rejectItemOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID programId = givenProgram(owner, "Owner's");
        UUID itemId = givenProgramItem(owner, programId, "V0");

        assertThatThrownBy(() -> push(other, programItemDelete(itemId, 0)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");

        assertThat(programItemRepository.findById(itemId)).isPresent();
    }

    @Test
    @DisplayName("baseVersion 이 없으면 요청을 거부한다")
    void rejectMissingBaseVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        PushChange change = new PushChange(PROGRAM_ITEM, itemId, DELETE, null, null);

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("values 가 있으면 요청을 거부한다")
    void rejectValues() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        PushChange change = new PushChange(PROGRAM_ITEM, itemId, DELETE, 0, Map.of("sortKey", "k0"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class);
    }
}
