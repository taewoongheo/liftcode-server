package com.liftcode.liftcode_server.sync.service.push.programitem;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("ProgramItem 생성 push 입력 검증")
class SyncPushProgramItemCreateValidationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("Program 이 없으면 요청을 거부한다")
    void rejectMissingProgram() {
        User user = newUser();
        UUID itemId = UUID.randomUUID();

        assertThatThrownBy(() -> push(user, programItemCreate(itemId, UUID.randomUUID(), "V0")))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Program not found");

        assertThat(programItemRepository.existsById(itemId)).isFalse();
    }

    @Test
    @DisplayName("다른 사용자의 Program 에 아이템을 만들면 요청을 거부한다")
    void rejectProgramOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID programId = givenProgram(owner, "Owner's");
        UUID itemId = UUID.randomUUID();

        assertThatThrownBy(() -> push(other, programItemCreate(itemId, programId, "V0")))
                .isInstanceOf(InvalidRequestException.class);

        assertThat(programItemRepository.existsById(itemId)).isFalse();
    }

    @Test
    @DisplayName("다른 사용자의 아이템 ID 로 생성하면 요청을 거부한다")
    void rejectItemOwnedByAnotherUser() {
        User owner = newUser();
        User other = newUser();
        UUID itemId = UUID.randomUUID();
        push(owner, programItemCreate(itemId, givenProgram(owner, "Owner's"), "V0"));
        flushAndClear();
        UUID otherProgram = givenProgram(other, "Other's");

        assertThatThrownBy(() -> push(other, programItemCreate(itemId, otherProgram, "k0")))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("한 operation 에서 같은 Program 의 두 아이템이 sortKey 를 겹쳐 쓰면 DB 유니크 제약이 push 를 거부한다")
    void rejectSortKeyRepeatedInOperation() {
        User user = newUser();
        UUID programId = UUID.randomUUID();

        assertThatThrownBy(() -> push(user,
                programCreate(programId, programValues("ProgramA")),
                programItemCreate(UUID.randomUUID(), programId, "V0"),
                programItemCreate(UUID.randomUUID(), programId, "V0")))
                .isInstanceOf(ConstraintViolationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"V", "00", "V00", "V!"})
    @DisplayName("sortKey 가 정규형 fractional index 가 아니면 요청을 거부한다")
    void rejectNonCanonicalSortKey(String sortKey) {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");

        assertThatThrownBy(() -> push(user, programItemCreate(UUID.randomUUID(), programId, sortKey)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("sortKey");
    }

    @Test
    @DisplayName("values 에 workoutId 처럼 모르는 키가 있으면 요청을 거부한다")
    void rejectUnknownKey() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        PushChange change = new PushChange(PROGRAM_ITEM, UUID.randomUUID(), CREATE, null, Map.of(
                "programId", programId.toString(), "sortKey", "V0", "workoutId", UUID.randomUUID().toString()));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("workoutId");
    }

    @Test
    @DisplayName("생성에 baseVersion 이 있으면 요청을 거부한다")
    void rejectBaseVersion() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        PushChange change = new PushChange(
                PROGRAM_ITEM, UUID.randomUUID(), CREATE, 0, programItemValues(programId, "V0"));

        assertThatThrownBy(() -> push(user, change))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("한 operation 이 혼자 일을 14개 넘게 추가하면 요청을 거부한다")
    void rejectItemLimitPassedByOperation() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        List<PushChange> changes = new ArrayList<>();
        for (char key = 'a'; key < 'a' + 15; key++) {
            changes.add(programItemCreate(UUID.randomUUID(), programId, key + "0"));
        }

        assertThatThrownBy(() -> push(user, changes.toArray(PushChange[]::new)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("more than 14 items");
    }
}
