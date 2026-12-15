package com.liftcode.liftcode_server.sync.service.push.program;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.program.domain.ProgramSelection;
import com.liftcode.liftcode_server.program.dto.ProgramSelectionState;
import com.liftcode.liftcode_server.program.repository.ProgramSelectionRepository;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind;
import com.liftcode.liftcode_server.sync.dto.pull.PullRequest;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import jakarta.annotation.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_SELECTION;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@DisplayName("프로그램 선택 push")
class SyncPushProgramSelectionTest extends SyncPushTestSupport {

    @Autowired
    private ProgramSelectionRepository selectionRepository;

    @Test
    @DisplayName("새 프로그램을 만들고 바로 선택하면, 선택을 먼저 보내도 한 operation 으로 반영한다")
    void createProgramAndSelectIt() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID selectionId = UUID.randomUUID();

        PushResponse response = push(user,
                select(selectionId, CREATE, null, programId),
                programCreate(programId, programValues("ProgramA")));
        flushAndClear();

        assertThat(selectedProgramId(selectionId)).isEqualTo(programId);
        assertThat(loggedChanges(response)).last().isEqualTo(new SyncChange(
                PROGRAM_SELECTION, selectionId, CREATE, 0, Map.of("programId", programId.toString())));
    }

    @Test
    @DisplayName("다른 프로그램을 선택하면 같은 행을 고치고 버전을 올린다")
    void selectAnotherProgram() {
        User user = newUser();
        UUID selectionId = givenSelection(user, givenProgram(user, "ProgramA"));
        UUID programB = givenProgram(user, "ProgramB");

        PushResponse response = push(user, select(selectionId, UPDATE, 0, programB));
        flushAndClear();

        assertThat(selectedProgramId(selectionId)).isEqualTo(programB);
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(
                PROGRAM_SELECTION, selectionId, UPDATE, 1, Map.of("programId", programB.toString())));
    }

    @Test
    @DisplayName("선택된 프로그램의 DELETE 만 보내면 선택이 비고, 선택의 버전과 기록은 바뀌지 않는다")
    void deleteSelectedProgram() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID selectionId = givenSelection(user, programId);

        PushResponse response = push(user, programDelete(programId, 0));
        flushAndClear();

        ProgramSelection selection = selectionRepository.findById(selectionId).orElseThrow();
        assertThat(selection.getProgram()).isNull();
        assertThat(selection.getVersion()).isZero();
        assertThat(loggedChanges(response)).extracting(SyncChange::resourceType).containsExactly(PROGRAM);
    }

    @Test
    @DisplayName("다른 기기가 선택된 프로그램을 지운 뒤에도, 오프라인에서 다른 프로그램을 고른 변경이 반영된다")
    void selectAfterAnotherDeviceDeletedSelectedProgram() {
        User user = newUser();
        UUID programA = givenProgram(user, "ProgramA");
        UUID programB = givenProgram(user, "ProgramB");
        UUID selectionId = givenSelection(user, programA);
        push(user, programDelete(programA, 0));
        flushAndClear();

        PushResult result = push(user, select(selectionId, UPDATE, 0, programB)).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(selectedProgramId(selectionId)).isEqualTo(programB);
    }

    @Test
    @DisplayName("선택을 비우는 변경과 프로그램의 DELETE 를 함께 보내도 반영한다")
    void clearSelectionAndDeleteProgram() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID selectionId = givenSelection(user, programId);

        PushResponse response = push(user, select(selectionId, UPDATE, 0, null), programDelete(programId, 0));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(selectedProgramId(selectionId)).isNull();
        assertThat(programRepository.findById(programId)).isEmpty();
    }

    @Test
    @DisplayName("선택된 프로그램을 지우면서 다른 프로그램을 선택하면 둘 다 반영한다")
    void deleteSelectedProgramAndSelectAnother() {
        User user = newUser();
        UUID programA = givenProgram(user, "ProgramA");
        UUID programB = givenProgram(user, "ProgramB");
        UUID selectionId = givenSelection(user, programA);

        PushResponse response = push(user, programDelete(programA, 0), select(selectionId, UPDATE, 0, programB));
        flushAndClear();

        assertThat(selectedProgramId(selectionId)).isEqualTo(programB);
        assertThat(loggedChanges(response)).extracting(SyncChange::resourceType, SyncChange::changeKind, SyncChange::version)
                .containsExactly(tuple(PROGRAM, DELETE, 1), tuple(PROGRAM_SELECTION, UPDATE, 1));
    }

    @Test
    @DisplayName("선택, 삭제, 다시 선택을 한 요청의 operation 세 개로 보내도 차례로 반영한다")
    void selectDeleteAndSelectInOneRequest() {
        User user = newUser();
        UUID programA = givenProgram(user, "ProgramA");
        UUID programB = givenProgram(user, "ProgramB");
        UUID selectionId = UUID.randomUUID();

        PushResponse response = pushOperations(user,
                List.of(select(selectionId, CREATE, null, programA)),
                List.of(programDelete(programA, 0)),
                List.of(select(selectionId, UPDATE, 0, programB)));
        flushAndClear();

        assertThat(response.results()).extracting(PushResult::status).containsOnly(APPLIED);
        assertThat(selectedProgramId(selectionId)).isEqualTo(programB);
    }

    @Test
    @DisplayName("같은 operation 이 지우는 프로그램을 선택하면 그 변경은 건너뛰고 이전 선택을 유지한다")
    void skipSelectingProgramDeletedInOperation() {
        User user = newUser();
        UUID programA = givenProgram(user, "ProgramA");
        UUID programB = givenProgram(user, "ProgramB");
        UUID selectionId = givenSelection(user, programA);

        PushResponse response = push(user, programDelete(programB, 0), select(selectionId, UPDATE, 0, programB));
        flushAndClear();

        assertThat(selectedProgramId(selectionId)).isEqualTo(programA);
        assertThat(loggedChanges(response)).extracting(SyncChange::resourceType).containsExactly(PROGRAM);
    }

    @Test
    @DisplayName("다른 기기가 먼저 선택을 바꿨으면 CONFLICT 로 응답한다")
    void conflictWhenAnotherDeviceChangedSelection() {
        User user = newUser();
        UUID programA = givenProgram(user, "ProgramA");
        UUID programB = givenProgram(user, "ProgramB");
        UUID selectionId = givenSelection(user, programA);
        push(user, select(selectionId, UPDATE, 0, programB));
        flushAndClear();

        PushResult result = push(user, select(selectionId, UPDATE, 0, null)).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_SELECTION, selectionId, 1));
    }

    @Test
    @DisplayName("다른 기기가 다른 ID 로 첫 선택을 먼저 만들었으면 CONFLICT 로 응답한다")
    void conflictWhenAnotherDeviceMadeFirstSelection() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID storedId = givenSelection(user, programId);

        PushResult result = push(user, select(UUID.randomUUID(), CREATE, null, programId)).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(PROGRAM_SELECTION, storedId, 0));
    }

    @Test
    @DisplayName("한 기기가 프로그램 이름을 바꾸고 다른 기기가 그 프로그램을 선택해도 충돌하지 않는다")
    void renameAndSelectDoNotConflict() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID selectionId = givenSelection(user, null);
        push(user, programUpdate(programId, 0, programValues("Renamed")));
        flushAndClear();

        PushResult result = push(user, select(selectionId, UPDATE, 0, programId)).results().get(0);

        assertThat(result.status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("없는 프로그램이나 다른 사용자의 프로그램은 선택할 수 없다")
    void rejectProgramUserDoesNotHave() {
        User user = newUser();
        UUID othersProgramId = givenProgram(newUser(), "Others");

        assertThatThrownBy(() -> push(user, select(UUID.randomUUID(), CREATE, null, UUID.randomUUID())))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Program not found");
        assertThatThrownBy(() -> push(user, select(UUID.randomUUID(), CREATE, null, othersProgramId)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("another user");
    }

    @Test
    @DisplayName("다른 사용자의 선택은 고칠 수 없다")
    void rejectSelectionOfAnotherUser() {
        User other = newUser();
        UUID othersSelectionId = givenSelection(other, givenProgram(other, "Others"));
        User user = newUser();

        assertThatThrownBy(() -> push(user, select(othersSelectionId, UPDATE, 0, null)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("another user");
    }

    @Test
    @DisplayName("선택의 DELETE 는 지원하지 않는다")
    void rejectDelete() {
        User user = newUser();
        UUID selectionId = givenSelection(user, null);

        assertThatThrownBy(() -> push(user, new PushChange(PROGRAM_SELECTION, selectionId, DELETE, 0, null)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unsupported change");
    }

    @Test
    @DisplayName("pull 은 선택한 프로그램을 돌려주고, 그 프로그램이 지워졌으면 null 을 돌려준다")
    void pullSelectionState() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID selectionId = givenSelection(user, programId);

        assertThat(pullResources(user)).contains(
                PullResource.existing(PROGRAM_SELECTION, selectionId, 0, new ProgramSelectionState(programId)));

        push(user, programDelete(programId, 0));
        flushAndClear();

        assertThat(pullResources(user)).contains(
                PullResource.existing(PROGRAM_SELECTION, selectionId, 0, new ProgramSelectionState(null)));
    }

    private List<PullResource> pullResources(User user) {
        return syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L)).resources();
    }

    private UUID givenSelection(User user, @Nullable UUID programId) {
        UUID selectionId = UUID.randomUUID();
        push(user, select(selectionId, CREATE, null, programId));
        flushAndClear();
        return selectionId;
    }

    private @Nullable UUID selectedProgramId(UUID selectionId) {
        ProgramSelection selection = selectionRepository.findById(selectionId).orElseThrow();
        return selection.getProgram() == null ? null : selection.getProgram().getId();
    }

    private static PushChange select(
            UUID selectionId, SyncChangeKind kind, @Nullable Integer baseVersion, @Nullable UUID programId) {
        return new PushChange(PROGRAM_SELECTION, selectionId, kind, baseVersion,
                Collections.singletonMap("programId", programId == null ? null : programId.toString()));
    }
}
