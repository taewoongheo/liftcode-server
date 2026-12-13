package com.liftcode.liftcode_server.sync.service.push.setting;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.setting.dto.StatisticsSettingState;
import com.liftcode.liftcode_server.setting.repository.StatisticsSettingRepository;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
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

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.STATISTICS_SETTING;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("통계 설정 push")
class SyncPushStatisticsSettingTest extends SyncPushTestSupport {

    @Autowired
    private StatisticsSettingRepository settingRepository;

    @Test
    @DisplayName("즐겨찾기를 고른 순서 그대로 저장하고 돌려준다")
    void keepFavoriteOrder() {
        User user = newUser();
        UUID settingId = UUID.randomUUID();
        List<String> favorites = List.of("muscle:chest", "exercise:plank", "exercise:barbell_bench_press");

        PushResponse response = push(user, settingCreate(settingId, favorites));
        flushAndClear();

        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(STATISTICS_SETTING, settingId, CREATE, 0, Map.of("favorites", favorites)));
        assertThat(syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L)).resources())
                .containsExactly(PullResource.existing(STATISTICS_SETTING, settingId, 0,
                        new StatisticsSettingState(favorites)));
    }

    @Test
    @DisplayName("고르지 않은 즐겨찾기는 null, 모두 뺀 즐겨찾기는 빈 목록으로 구분해 저장한다")
    void keepNullApartFromEmpty() {
        User user = newUser();
        UUID settingId = UUID.randomUUID();
        push(user, settingCreate(settingId, null));
        flushAndClear();
        assertThat(settingRepository.findById(settingId).orElseThrow().getFavoritesJson()).isNull();

        PushResponse response = push(user, settingUpdate(settingId, 0, List.of()));
        flushAndClear();

        assertThat(settingRepository.findById(settingId).orElseThrow().getFavoritesJson()).isEqualTo("[]");
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(STATISTICS_SETTING, settingId, UPDATE, 1, Map.of("favorites", List.of())));
    }

    @Test
    @DisplayName("같은 즐겨찾기로 고치면 DB 의 JSON 형식이 달라도 버전을 올리지 않는다")
    void updateWithSameFavorites() {
        User user = newUser();
        UUID settingId = givenSetting(user, List.of("exercise:plank", "muscle:chest"));

        PushResponse response = push(user, settingUpdate(settingId, 0, List.of("exercise:plank", "muscle:chest")));
        flushAndClear();

        assertThat(settingRepository.findById(settingId).orElseThrow().getVersion()).isZero();
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(STATISTICS_SETTING, settingId, UPDATE, 0, Map.of()));
    }

    @Test
    @DisplayName("다른 기기가 다른 ID 로 설정을 먼저 만들었으면 CONFLICT 로 응답한다")
    void conflictWhenAnotherDeviceCreatedSetting() {
        User user = newUser();
        UUID storedId = givenSetting(user, List.of("exercise:plank"));

        PushResult result = push(user, settingCreate(UUID.randomUUID(), List.of("muscle:chest"))).results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(STATISTICS_SETTING, storedId, 0));
    }

    @Test
    @DisplayName("설정을 지운다")
    void deleteSetting() {
        User user = newUser();
        UUID settingId = givenSetting(user, List.of("exercise:plank"));

        PushResult result = push(user, new PushChange(STATISTICS_SETTING, settingId, DELETE, 0, null)).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(settingRepository.findById(settingId)).isEmpty();
    }

    @Test
    @DisplayName("형식이 틀리거나, 겹치거나, 카탈로그에 없는 운동인 즐겨찾기는 요청을 거부한다")
    void rejectInvalidFavorites() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, settingCreate(UUID.randomUUID(), List.of("plank"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("favorites");
        assertThatThrownBy(() -> push(user, settingCreate(UUID.randomUUID(), List.of("muscle:chest", "muscle:chest"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Duplicate");
        assertThatThrownBy(() -> push(user, settingCreate(UUID.randomUUID(), List.of("exercise:not_an_exercise"))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Exercise not in the catalog");
        assertThatThrownBy(() -> push(user, settingCreate(UUID.randomUUID(), Arrays.asList("muscle:chest", null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("favorites");
    }

    private UUID givenSetting(User user, List<String> favorites) {
        UUID settingId = UUID.randomUUID();
        push(user, settingCreate(settingId, favorites));
        flushAndClear();
        return settingId;
    }

    private static PushChange settingCreate(UUID settingId, @Nullable List<String> favorites) {
        return new PushChange(STATISTICS_SETTING, settingId, CREATE, null, favoritesValues(favorites));
    }

    private static PushChange settingUpdate(UUID settingId, int baseVersion, @Nullable List<String> favorites) {
        return new PushChange(STATISTICS_SETTING, settingId, UPDATE, baseVersion, favoritesValues(favorites));
    }

    private static Map<String, Object> favoritesValues(@Nullable List<String> favorites) {
        Map<String, Object> values = new HashMap<>();
        values.put("favorites", favorites);
        return values;
    }
}
