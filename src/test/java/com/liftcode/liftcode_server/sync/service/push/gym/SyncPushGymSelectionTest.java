package com.liftcode.liftcode_server.sync.service.push.gym;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.gym.domain.GymSelection;
import com.liftcode.liftcode_server.gym.dto.GymSelectionState;
import com.liftcode.liftcode_server.gym.repository.GymSelectionRepository;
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
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM_SELECTION;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("기본 헬스장 선택 push")
class SyncPushGymSelectionTest extends SyncPushTestSupport {

    @Autowired
    private GymSelectionRepository selectionRepository;

    @Test
    @DisplayName("새 헬스장을 만들고 바로 기본으로 정하면 한 operation 으로 반영한다")
    void createGymAndSelectIt() {
        User user = newUser();
        UUID gymId = UUID.randomUUID();
        UUID selectionId = UUID.randomUUID();

        PushResponse response = push(user,
                select(selectionId, CREATE, null, gymId),
                gymCreate(gymId, gymValues("Home", List.of("barbell"), List.of("barbell_bench_press"))));
        flushAndClear();

        assertThat(selectedGymId(selectionId)).isEqualTo(gymId);
        assertThat(loggedChanges(response)).last().isEqualTo(new SyncChange(
                GYM_SELECTION, selectionId, CREATE, 0, Map.of("gymId", gymId.toString())));
    }

    @Test
    @DisplayName("기본 헬스장을 바꾸면 같은 행을 고치고 버전을 올린다")
    void selectAnotherGym() {
        User user = newUser();
        UUID selectionId = givenSelection(user, givenGym(user));
        UUID gymB = givenGym(user);

        PushResponse response = push(user, select(selectionId, UPDATE, 0, gymB));
        flushAndClear();

        assertThat(selectedGymId(selectionId)).isEqualTo(gymB);
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(
                GYM_SELECTION, selectionId, UPDATE, 1, Map.of("gymId", gymB.toString())));
    }

    @Test
    @DisplayName("기본 헬스장을 지우면 선택이 비고, 오프라인에서 다른 헬스장을 고른 변경은 그 뒤에도 반영된다")
    void deleteSelectedGym() {
        User user = newUser();
        UUID gymA = givenGym(user);
        UUID gymB = givenGym(user);
        UUID selectionId = givenSelection(user, gymA);

        PushResponse response = push(user, new PushChange(GYM, gymA, DELETE, 0, null));
        flushAndClear();

        assertThat(selectedGymId(selectionId)).isNull();
        assertThat(loggedChanges(response)).extracting(SyncChange::resourceType).containsExactly(GYM);

        PushResult result = push(user, select(selectionId, UPDATE, 0, gymB)).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(selectedGymId(selectionId)).isEqualTo(gymB);
    }

    @Test
    @DisplayName("기본 헬스장을 지우면서 다른 헬스장을 기본으로 정하면 둘 다 반영한다")
    void deleteSelectedGymAndSelectAnother() {
        User user = newUser();
        UUID gymA = givenGym(user);
        UUID gymB = givenGym(user);
        UUID selectionId = givenSelection(user, gymA);

        push(user, new PushChange(GYM, gymA, DELETE, 0, null), select(selectionId, UPDATE, 0, gymB));
        flushAndClear();

        assertThat(selectedGymId(selectionId)).isEqualTo(gymB);
        assertThat(gymRepository.findById(gymA)).isEmpty();
    }

    @Test
    @DisplayName("다른 기기가 다른 ID 로 기본 헬스장을 먼저 정했으면 CONFLICT 로 응답한다")
    void conflictWhenAnotherDeviceMadeFirstSelection() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID storedId = givenSelection(user, gymId);

        PushResult result = push(user, select(UUID.randomUUID(), CREATE, null, gymId)).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(GYM_SELECTION, storedId, 0));
    }

    @Test
    @DisplayName("다른 사용자의 헬스장은 기본으로 정할 수 없다")
    void rejectGymOfAnotherUser() {
        User user = newUser();
        UUID othersGymId = givenGym(newUser());

        assertThatThrownBy(() -> push(user, select(UUID.randomUUID(), CREATE, null, othersGymId)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("another user");
    }

    @Test
    @DisplayName("pull 은 기본 헬스장을 돌려준다")
    void pullSelectionState() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID selectionId = givenSelection(user, gymId);

        assertThat(syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L)).resources())
                .contains(PullResource.existing(GYM_SELECTION, selectionId, 0, new GymSelectionState(gymId)));
    }

    private UUID givenSelection(User user, UUID gymId) {
        UUID selectionId = UUID.randomUUID();
        push(user, select(selectionId, CREATE, null, gymId));
        flushAndClear();
        return selectionId;
    }

    private @Nullable UUID selectedGymId(UUID selectionId) {
        GymSelection selection = selectionRepository.findById(selectionId).orElseThrow();
        return selection.getGym() == null ? null : selection.getGym().getId();
    }

    private static PushChange select(
            UUID selectionId, SyncChangeKind kind, @Nullable Integer baseVersion, @Nullable UUID gymId) {
        return new PushChange(GYM_SELECTION, selectionId, kind, baseVersion,
                Collections.singletonMap("gymId", gymId == null ? null : gymId.toString()));
    }
}
