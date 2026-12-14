package com.liftcode.liftcode_server.sync.service.push.gym;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("헬스장 삭제 push")
class SyncPushGymDeleteTest extends SyncPushTestSupport {

    @Test
    @DisplayName("헬스장을 지우면 무게 설정도 함께 지우고 헬스장의 DELETE 만 기록한다")
    void deleteGymWithWeightSettings() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));

        PushResponse response = push(user, gymDelete(gymId, 0));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(gymRepository.findById(gymId)).isEmpty();
        assertThat(gymEquipmentWeightSettingRepository.findById(settingId)).isEmpty();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(GYM, gymId, DELETE, 1, null));
    }

    @Test
    @DisplayName("마지막 헬스장도 지울 수 있다")
    void deleteLastGym() {
        User user = newUser();
        UUID gymId = givenGym(user);

        PushResponse response = push(user, gymDelete(gymId, 0));

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("다른 기기가 먼저 바꿨으면 CONFLICT 로 응답하고 지우지 않는다")
    void conflictOnStaleBaseVersion() {
        User user = newUser();
        UUID gymId = givenGym(user);
        push(user, gymUpdate(gymId, 0, gymValues("Office", List.of(), List.of())));
        flushAndClear();

        PushResult result = push(user, gymDelete(gymId, 0)).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(GYM, gymId, 1));
        assertThat(gymRepository.findById(gymId)).isPresent();
    }

    @Test
    @DisplayName("다른 사용자의 헬스장을 지우면 요청을 거부한다")
    void rejectOthersGym() {
        UUID gymId = givenGym(newUser());
        User user = newUser();

        assertThatThrownBy(() -> push(user, gymDelete(gymId, 0)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");
    }
}
