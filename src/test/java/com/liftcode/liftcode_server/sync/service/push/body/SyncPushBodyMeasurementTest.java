package com.liftcode.liftcode_server.sync.service.push.body;

import com.liftcode.liftcode_server.body.domain.BodyMeasurement;
import com.liftcode.liftcode_server.body.dto.BodyMeasurementState;
import com.liftcode.liftcode_server.body.repository.BodyMeasurementRepository;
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

import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.BODY_MEASUREMENT;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("신체 측정 push")
class SyncPushBodyMeasurementTest extends SyncPushTestSupport {

    private static final String MEASURED_AT = "2026-12-12T23:30:00Z";

    @Autowired
    private BodyMeasurementRepository measurementRepository;

    @Test
    @DisplayName("측정을 만들면 버전 0 으로 저장하고, 사용자의 날짜를 그대로 기록한다")
    void createMeasurement() {
        User user = newUser();
        UUID measurementId = UUID.randomUUID();

        PushResponse response = push(user, measurementCreate(measurementId, measurementValues(72.5, null, 31.0)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        BodyMeasurement measurement = measurementRepository.findById(measurementId).orElseThrow();
        assertThat(measurement.getMeasuredAt()).isEqualTo(Instant.parse(MEASURED_AT));
        assertThat(measurement.getMeasuredOn()).isEqualTo(LocalDate.parse("2026-12-13"));
        assertThat(measurement.getBodyFatPercentage()).isNull();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(BODY_MEASUREMENT, measurementId, CREATE, 0,
                measurementValues(72.5, null, 31.0)));
    }

    @Test
    @DisplayName("측정 시각은 DB 처럼 마이크로초까지만 저장하고 기록해, 같은 시각을 다시 보내면 버전이 그대로다")
    void cutMeasuredAtToMicroseconds() {
        User user = newUser();
        UUID measurementId = UUID.randomUUID();
        Map<String, Object> values = measurementValues(72.5, null, null);
        values.put("measuredAt", "2026-12-12T10:00:00.123456789Z");

        PushResponse created = push(user, measurementCreate(measurementId, values));
        flushAndClear();
        PushResponse updated = push(user, new PushChange(BODY_MEASUREMENT, measurementId, UPDATE, 0, values));
        flushAndClear();

        Instant micros = Instant.parse("2026-12-12T10:00:00.123456Z");
        BodyMeasurement measurement = measurementRepository.findById(measurementId).orElseThrow();
        assertThat(measurement.getMeasuredAt()).isEqualTo(micros);
        assertThat(measurement.getVersion()).isZero();
        assertThat(loggedChanges(created).get(0).values()).containsEntry("measuredAt", "2026-12-12T10:00:00.123456Z");
        assertThat(loggedChanges(updated)).containsExactly(
                new SyncChange(BODY_MEASUREMENT, measurementId, UPDATE, 0, Map.of()));
    }

    @Test
    @DisplayName("같은 날 여러 측정을 만들 수 있다")
    void createSeveralMeasurementsOnOneDay() {
        User user = newUser();

        PushResult result = push(user,
                measurementCreate(UUID.randomUUID(), measurementValues(72.5, null, null)),
                measurementCreate(UUID.randomUUID(), measurementValues(72.0, null, null))).results().get(0);

        assertThat(result.status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("측정을 고치면 버전을 올리고 바뀐 값만 기록한다")
    void updateMeasurement() {
        User user = newUser();
        UUID measurementId = givenMeasurement(user);

        PushResponse response = push(user, new PushChange(BODY_MEASUREMENT, measurementId, UPDATE, 0,
                measurementValues(72.5, 18.0, null)));
        flushAndClear();

        assertThat(measurementRepository.findById(measurementId).orElseThrow().getBodyFatPercentage()).isEqualTo(18.0);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(BODY_MEASUREMENT, measurementId, UPDATE, 1, Map.of("bodyFatPercentage", 18.0)));
    }

    @Test
    @DisplayName("다른 기기가 먼저 지웠다 다시 고치면 요청을 거부한다")
    void rejectUpdateOfDeletedMeasurement() {
        User user = newUser();
        UUID measurementId = givenMeasurement(user);
        push(user, new PushChange(BODY_MEASUREMENT, measurementId, DELETE, 0, null));
        flushAndClear();

        assertThatThrownBy(() -> push(user, new PushChange(BODY_MEASUREMENT, measurementId, UPDATE, 0,
                measurementValues(70.0, null, null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Body measurement not found");
    }

    @Test
    @DisplayName("다른 기기가 먼저 고쳤으면 지우지 않고 CONFLICT 로 응답한다")
    void conflictOnStaleDelete() {
        User user = newUser();
        UUID measurementId = givenMeasurement(user);
        push(user, new PushChange(BODY_MEASUREMENT, measurementId, UPDATE, 0, measurementValues(70.0, null, null)));
        flushAndClear();

        PushResult result = push(user, new PushChange(BODY_MEASUREMENT, measurementId, DELETE, 0, null))
                .results().get(0);

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(BODY_MEASUREMENT, measurementId, 1));
        assertThat(measurementRepository.findById(measurementId)).isPresent();
    }

    @Test
    @DisplayName("값이 하나도 없으면 요청을 거부한다")
    void rejectMeasurementWithoutValues() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, measurementCreate(UUID.randomUUID(), measurementValues(null, null, null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("At least one");
    }

    @Test
    @DisplayName("범위를 벗어난 값은 요청을 거부한다")
    void rejectOutOfRangeValues() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, measurementCreate(UUID.randomUUID(), measurementValues(0.0, null, null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("weightKg");
        assertThatThrownBy(() -> push(user, measurementCreate(UUID.randomUUID(), measurementValues(null, 100.5, null))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("bodyFatPercentage");
    }

    @Test
    @DisplayName("measuredOn 이 날짜가 아니면 요청을 거부한다")
    void rejectInvalidDate() {
        User user = newUser();
        Map<String, Object> values = measurementValues(72.5, null, null);
        values.put("measuredOn", "2026-13-01");

        assertThatThrownBy(() -> push(user, measurementCreate(UUID.randomUUID(), values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("measuredOn");
    }

    @Test
    @DisplayName("pull 은 측정의 모든 값을 돌려준다")
    void pullMeasurementState() {
        User user = newUser();
        UUID measurementId = givenMeasurement(user);

        assertThat(syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L)).resources())
                .containsExactly(PullResource.existing(BODY_MEASUREMENT, measurementId, 0, new BodyMeasurementState(
                        Instant.parse(MEASURED_AT), LocalDate.parse("2026-12-13"), 72.5, null, null)));
    }

    private UUID givenMeasurement(User user) {
        UUID measurementId = UUID.randomUUID();
        push(user, measurementCreate(measurementId, measurementValues(72.5, null, null)));
        flushAndClear();
        return measurementId;
    }

    private static PushChange measurementCreate(UUID measurementId, Map<String, Object> values) {
        return new PushChange(BODY_MEASUREMENT, measurementId, CREATE, null, values);
    }

    /** Measured just before midnight UTC, on the user's next local day. */
    private static Map<String, Object> measurementValues(@Nullable Double weightKg, @Nullable Double bodyFatPercentage,
                                                         @Nullable Double skeletalMuscleMassKg) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("measuredAt", MEASURED_AT);
        values.put("measuredOn", "2026-12-13");
        values.put("weightKg", weightKg);
        values.put("bodyFatPercentage", bodyFatPercentage);
        values.put("skeletalMuscleMassKg", skeletalMuscleMassKg);
        return values;
    }
}
