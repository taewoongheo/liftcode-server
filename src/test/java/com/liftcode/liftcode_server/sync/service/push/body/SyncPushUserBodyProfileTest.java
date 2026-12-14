package com.liftcode.liftcode_server.sync.service.push.body;

import com.liftcode.liftcode_server.body.domain.UserBodyProfile;
import com.liftcode.liftcode_server.body.domain.UserBodyProfile.Sex;
import com.liftcode.liftcode_server.body.dto.UserBodyProfileState;
import com.liftcode.liftcode_server.body.repository.UserBodyProfileRepository;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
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

import java.time.Year;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.USER_BODY_PROFILE;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("신체 프로필 push")
class SyncPushUserBodyProfileTest extends SyncPushTestSupport {

    @Autowired
    private UserBodyProfileRepository profileRepository;

    @Test
    @DisplayName("프로필을 만들면 무작위 ID 와 버전 0 으로 저장하고 모든 값을 기록한다")
    void createProfile() {
        User user = newUser();
        UUID profileId = UUID.randomUUID();

        PushResponse response = push(user, profileCreate(profileId, profileValues("FEMALE", 1990, 165.0, 55.5)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        UserBodyProfile profile = profileRepository.findById(profileId).orElseThrow();
        assertThat(profile.getUser().getId()).isEqualTo(user.getId());
        assertThat(profile.getSex()).isEqualTo(Sex.FEMALE);
        assertThat(profile.getBirthYear()).isEqualTo(1990);
        assertThat(profile.getVersion()).isZero();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(USER_BODY_PROFILE, profileId, CREATE, 0,
                profileValues("FEMALE", 1990, 165.0, 55.5)));
    }

    @Test
    @DisplayName("모든 값이 null 인 프로필도 만들 수 있다")
    void createEmptyProfile() {
        User user = newUser();
        UUID profileId = UUID.randomUUID();

        PushResponse response = push(user, profileCreate(profileId, profileValues(null, null, null, null)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(profileRepository.findById(profileId).orElseThrow().getSex()).isNull();
    }

    @Test
    @DisplayName("다른 기기가 다른 ID 로 프로필을 먼저 만들었으면 CONFLICT 로 응답하고 그 프로필을 담는다")
    void conflictWhenAnotherDeviceCreatedProfile() {
        User user = newUser();
        UUID storedId = givenProfile(user);
        UUID profileId = UUID.randomUUID();

        PushResult result = push(user, profileCreate(profileId, profileValues("MALE", 1985, 180.0, 80.0)))
                .results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(USER_BODY_PROFILE, storedId, 0));
        assertThat(profileRepository.findById(profileId)).isEmpty();
    }

    @Test
    @DisplayName("한 operation 에서 프로필을 지우고 새 ID 로 다시 만들 수 있다")
    void deleteAndCreateAgainInOneOperation() {
        User user = newUser();
        UUID storedId = givenProfile(user);
        UUID profileId = UUID.randomUUID();

        PushResult result = push(user,
                profileCreate(profileId, profileValues("MALE", 1985, 180.0, 80.0)),
                new PushChange(USER_BODY_PROFILE, storedId, DELETE, 0, null)).results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(profileRepository.findById(storedId)).isEmpty();
        assertThat(profileRepository.findById(profileId).orElseThrow().getSex()).isEqualTo(Sex.MALE);
    }

    @Test
    @DisplayName("한 operation 에서 프로필을 두 개 만들면 요청을 거부한다")
    void rejectTwoProfilesInOneOperation() {
        User user = newUser();

        assertThatThrownBy(() -> push(user,
                profileCreate(UUID.randomUUID(), profileValues(null, null, null, null)),
                profileCreate(UUID.randomUUID(), profileValues(null, null, null, null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("more than one body profile");
    }

    @Test
    @DisplayName("다른 사용자에게 프로필이 있어도 프로필을 만든다")
    void createWhenAnotherUserHasProfile() {
        givenProfile(newUser());
        User user = newUser();

        PushResult result = push(user, profileCreate(UUID.randomUUID(), profileValues(null, null, null, null)))
                .results().get(0);

        assertThat(result.status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("프로필을 고치면 버전을 올리고 바뀐 값만 기록한다")
    void updateProfile() {
        User user = newUser();
        UUID profileId = givenProfile(user);

        PushResponse response = push(user, profileUpdate(profileId, 0, profileValues("FEMALE", 1990, 165.0, 57.0)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(profileRepository.findById(profileId).orElseThrow().getWeightKg()).isEqualTo(57.0);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(USER_BODY_PROFILE, profileId, UPDATE, 1, Map.of("weightKg", 57.0)));
    }

    @Test
    @DisplayName("다른 기기가 먼저 고쳤으면 CONFLICT 로 응답한다")
    void conflictOnStaleBaseVersion() {
        User user = newUser();
        UUID profileId = givenProfile(user);
        push(user, profileUpdate(profileId, 0, profileValues("FEMALE", 1990, 165.0, 57.0)));
        flushAndClear();

        PushResult result = push(user, profileUpdate(profileId, 0, profileValues("FEMALE", 1990, 165.0, 58.0)))
                .results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(USER_BODY_PROFILE, profileId, 1));
    }

    @Test
    @DisplayName("프로필을 지우면 DELETE 를 기본 버전 + 1 로 기록한다")
    void deleteProfile() {
        User user = newUser();
        UUID profileId = givenProfile(user);

        PushResponse response = push(user, new PushChange(USER_BODY_PROFILE, profileId, DELETE, 0, null));
        flushAndClear();

        assertThat(profileRepository.findById(profileId)).isEmpty();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(USER_BODY_PROFILE, profileId, DELETE, 1, null));
    }

    @Test
    @DisplayName("다른 사용자의 프로필을 고치면 요청을 거부한다")
    void rejectProfileOfAnotherUser() {
        UUID profileId = givenProfile(newUser());

        assertThatThrownBy(() -> push(newUser(), profileUpdate(profileId, 0, profileValues(null, null, null, null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");
    }

    @Test
    @DisplayName("값의 일부만 보내면 요청을 거부한다")
    void rejectPartialProfile() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, profileCreate(UUID.randomUUID(), profileValues("FEMALE", 1990, null, null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("all set or all null");
    }

    @Test
    @DisplayName("범위를 벗어난 값은 요청을 거부한다")
    void rejectOutOfRangeValues() {
        User user = newUser();
        int nextYear = Year.now().getValue() + 1;

        assertThatThrownBy(() -> push(user, profileCreate(UUID.randomUUID(), profileValues("FEMALE", nextYear, 165.0, 55.0))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("birthYear");
        assertThatThrownBy(() -> push(user, profileCreate(UUID.randomUUID(), profileValues("FEMALE", 1990, 79.0, 55.0))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("heightCm");
        assertThatThrownBy(() -> push(user, profileCreate(UUID.randomUUID(), profileValues("FEMALE", 1990, 165.0, 301.0))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("weightKg");
    }

    @Test
    @DisplayName("pull 은 프로필의 모든 값을 돌려준다")
    void pullProfileState() {
        User user = newUser();
        UUID profileId = givenProfile(user);

        List<PullResource> resources = syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L))
                .resources();

        assertThat(resources).containsExactly(PullResource.existing(USER_BODY_PROFILE, profileId, 0,
                new UserBodyProfileState(Sex.FEMALE, 1990, 165.0, 55.5)));
    }

    private UUID givenProfile(User user) {
        UUID profileId = UUID.randomUUID();
        push(user, profileCreate(profileId, profileValues("FEMALE", 1990, 165.0, 55.5)));
        flushAndClear();
        return profileId;
    }

    private static PushChange profileCreate(UUID profileId, Map<String, Object> values) {
        return new PushChange(USER_BODY_PROFILE, profileId, CREATE, null, values);
    }

    private static PushChange profileUpdate(UUID profileId, int baseVersion, Map<String, Object> values) {
        return new PushChange(USER_BODY_PROFILE, profileId, UPDATE, baseVersion, values);
    }

    private static Map<String, Object> profileValues(@Nullable String sex, @Nullable Integer birthYear,
                                                     @Nullable Double heightCm, @Nullable Double weightKg) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("sex", sex);
        values.put("birthYear", birthYear);
        values.put("heightCm", heightCm);
        values.put("weightKg", weightKg);
        return values;
    }
}
