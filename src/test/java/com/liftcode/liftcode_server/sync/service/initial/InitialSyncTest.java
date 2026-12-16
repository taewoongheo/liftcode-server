package com.liftcode.liftcode_server.sync.service.initial;

import com.liftcode.liftcode_server.exception.UnauthenticatedException;
import com.liftcode.liftcode_server.sync.domain.change.SyncResourceType;
import com.liftcode.liftcode_server.sync.dto.initial.InitialSyncResponse;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.pull.PullResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPullTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.*;
import static com.liftcode.liftcode_server.workout.domain.SetType.DROP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("첫 동기화")
class InitialSyncTest extends SyncPullTestSupport {

    private static final List<String> EXERCISE_KEYS = List.of(
            "barbell_bench_press", "barbell_back_squat", "barbell_overhead_press", "cable_crossover");

    @Test
    @DisplayName("모든 종류의 데이터를 부모부터 내려주고, 처음부터 pull 한 결과와 같다")
    void readEveryType() {
        User user = newUser();
        givenEveryType(user);

        InitialSyncResponse response = readAll(user);

        List<SyncResourceType> types = response.resources().stream().map(PullResource::resourceType).toList();
        // USER has no handler, because the app never sends it.
        assertThat(EnumSet.copyOf(types)).isEqualTo(EnumSet.complementOf(EnumSet.of(USER)));
        assertThat(types).isSorted();

        PullResponse pulled = pull(user, UUID.randomUUID(), 0L);
        assertThat(response.resources()).containsExactlyInAnyOrderElementsOf(pulled.resources());
        assertThat(response.lastSequence()).isEqualTo(pulled.lastSequence());
    }

    @Test
    @DisplayName("드롭 세트는 그 묶음의 첫 세트 뒤에 온다")
    void returnFirstSetOfGroupBeforeOthers() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID parentId = givenWorkoutSet(user, exerciseId, null, "V1", DROP);
        UUID dropId = givenWorkoutSet(user, exerciseId, parentId, "V2", DROP);
        // PostgreSQL stores the moved set as a new row, after the other one. An index would still return the sets by
        // sort key, so the query must read the table itself to show a missing order.
        pushed(user, workoutSetUpdate(parentId, 0, workoutSetUpdateValues(null, "V0", DROP, 8, 10)));
        em.createNativeQuery("set local enable_indexscan = off").executeUpdate();
        em.createNativeQuery("set local enable_bitmapscan = off").executeUpdate();

        assertThat(readAll(user).resources())
                .filteredOn(resource -> resource.resourceType() == WORKOUT_SET)
                .extracting(PullResource::resourceId)
                .containsExactly(parentId, dropId);
    }

    @Test
    @DisplayName("다른 사용자의 데이터와 지운 데이터는 내려주지 않는다")
    void leaveOutOthersAndDeletedResources() {
        User user = newUser();
        UUID kept = givenProgram(user, "ProgramA");
        UUID deleted = givenProgram(user, "ProgramB");
        pushed(user, programDelete(deleted, 0));
        givenEveryType(newUser());

        assertThat(readAll(user).resources()).extracting(PullResource::resourceId).containsExactly(kept);
    }

    @Test
    @DisplayName("데이터가 없으면 빈 목록과 0 을 내려준다")
    void readNothing() {
        assertThat(readAll(newUser())).isEqualTo(new InitialSyncResponse(0, List.of()));
    }

    @Test
    @DisplayName("받은 lastSequence 부터 pull 하면 그 뒤의 변경만 받는다")
    void pullAfterInitialSync() {
        User user = newUser();
        givenProgram(user, "ProgramA");
        long lastSequence = readAll(user).lastSequence();
        UUID later = givenProgram(user, "ProgramB");

        PullResponse pulled = pull(user, UUID.randomUUID(), lastSequence);

        assertThat(pulled.resources()).extracting(PullResource::resourceId).containsExactly(later);
    }

    @Test
    @DisplayName("change log 의 옛 기록이 지워져도 데이터를 모두 내려준다")
    void readWithoutOldChangeLog() {
        User user = newUser();
        UUID oldId = givenProgram(user, "ProgramA");
        UUID newId = givenProgram(user, "ProgramB");
        long lastSequence = readAll(user).lastSequence();
        em.createQuery("delete from SyncChangeLog l where l.sequence < :last")
                .setParameter("last", lastSequence).executeUpdate();

        InitialSyncResponse response = readAll(user);

        assertThat(response.resources()).extracting(PullResource::resourceId).containsExactlyInAnyOrder(oldId, newId);
        assertThat(response.lastSequence()).isEqualTo(lastSequence);
    }

    @Test
    @DisplayName("데이터가 늘어도 쿼리 수는 늘지 않는다")
    void readWithFixedQueryCount() {
        User user = newUser();
        givenEveryType(user);
        long queriesForOne = countReadQueries(user);
        for (int i = 1; i <= 3; i++) {
            givenRepeatableTypes(user, i);
        }

        assertThat(countReadQueries(user)).isEqualTo(queriesForOne);
    }

    @Test
    @DisplayName("자원이 쿼리 하나의 파라미터 한도보다 많아도 첫 동기화와 pull 이 모두 내려준다")
    void readMoreResourcesThanQueryParameters() {
        User user = newUser();
        // PostgreSQL takes at most 65,535 parameters in a statement.
        int count = 70_000;
        em.createNativeQuery("""
                insert into body_measurements
                    (id, user_id, version, measured_at, measured_on, weight_kg, created_at, updated_at)
                select gen_random_uuid(), :userId, 0, now(), current_date, 70, now(), now()
                from generate_series(1, :count)
                """).setParameter("userId", user.getId()).setParameter("count", count).executeUpdate();
        em.createNativeQuery("""
                insert into sync_change_log (user_id, operation_id, device_id, occurred_at, created_at, changes)
                select user_id, gen_random_uuid(), gen_random_uuid(), now(), now(), jsonb_agg(jsonb_build_object(
                    'resourceType', 'BODY_MEASUREMENT', 'resourceId', id, 'changeKind', 'CREATE', 'version', 0,
                    'values', '{}'\\:\\:jsonb))
                from body_measurements where user_id = :userId group by user_id
                """).setParameter("userId", user.getId()).executeUpdate();
        flushAndClear();

        assertThat(readAll(user).resources()).hasSize(count);
        assertThat(pull(user, UUID.randomUUID(), 0L).resources()).hasSize(count);
    }

    @Test
    @DisplayName("삭제된 계정이면 거부한다")
    void rejectDeletedUser() {
        assertThatThrownBy(() -> syncService.readAll(UUID.randomUUID())).isInstanceOf(UnauthenticatedException.class);
    }

    private InitialSyncResponse readAll(User user) {
        InitialSyncResponse response = syncService.readAll(user.getId());
        flushAndClear();
        return response;
    }

    private long countReadQueries(User user) {
        Statistics statistics = em.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            readAll(user);
            return statistics.getPrepareStatementCount();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }

    /** Gives the user one resource of each type, and a group of two sets. */
    private void givenEveryType(User user) {
        pushed(user,
                create(USER_BODY_PROFILE, values("sex", "MALE", "birthYear", 1999, "heightCm", 175.0, "weightKg", 70.0)),
                create(MEASUREMENT_SETTING, values("distanceUnit", "KM")),
                create(WORKOUT_SETTING, values("rirTrackingEnabled", true, "restTimerEnabled", true)),
                create(STATISTICS_SETTING, values("favorites", List.of("exercise:barbell_bench_press"))),
                create(REST_TIMER_CATEGORY_OVERRIDE, values("category", "COMPOUND_UPPER", "duration", 120)),
                create(WARMUP_DEFAULT_SCHEME, values("steps", List.of(values("weightPercentage", 50, "reps", 8)))));
        Parents parents = givenRepeatableTypes(user, 0);
        pushed(user,
                create(GYM_SELECTION, values("gymId", parents.gymId().toString())),
                create(PROGRAM_SELECTION, values("programId", parents.programId().toString())));
    }

    /** Gives the user one resource of each type that a user can have several of. */
    private Parents givenRepeatableTypes(User user, int number) {
        String exerciseKey = EXERCISE_KEYS.get(number);
        pushed(user,
                create(BODY_MEASUREMENT, values("measuredAt", "2026-12-12T23:30:00Z", "measuredOn", "2026-12-13",
                        "weightKg", 70.0, "bodyFatPercentage", null, "skeletalMuscleMassKg", null)),
                create(GOAL, values("goal", values("startedAt", "2026-12-01T00:00:00.000Z",
                        "updatedAt", "2026-12-01T00:00:00.000Z", "endedAt", null, "direction", "Bench my body weight",
                        "conditions", List.of(values("id", "c1", "item", values("kind", "exercise",
                                        "exerciseKey", "barbell_bench_press", "metric", "e1rm"),
                                "comparison", "atLeast", "value", 100))))),
                create(REST_TIMER_EXERCISE_OVERRIDE, values("exerciseId", exerciseKey, "duration", 90)),
                create(WARMUP_SCHEME, values("exerciseKey", exerciseKey,
                        "steps", List.of(values("weightPercentage", 40, "reps", 8)))));
        givenExerciseNote(user, exerciseKey, "Elbows in");

        UUID gymId = givenGym(user);
        givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(10.0, 20.0)));
        givenWeightSetting(user, gymId, "dumbbells", rangeValues(List.of(range(0, 2.0, 30.0, 2.0))));

        UUID programId = givenProgram(user, "Program" + number);
        UUID itemId = givenProgramItem(user, programId, "V0");
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, itemId, "Push"), exerciseKey, "V0");
        givenWorkoutSet(user, exerciseId, givenWorkoutSet(user, exerciseId, null, "V0", DROP), "V1", DROP);

        UUID setLogId = UUID.randomUUID();
        pushed(user,
                workoutLogCreate(UUID.randomUUID(), workoutLogValues("Push", List.of(
                        exerciseLogValues(UUID.randomUUID(), exerciseKey, "WEIGHT_REPS", List.of(
                                setLogValues(setLogId, null, "DROP", 60.0, 10),
                                setLogValues(UUID.randomUUID(), setLogId, "DROP", 40.0, 8)))))),
                restLogCreate(UUID.randomUUID(), restLogValues(programId, itemId, "Program" + number, 0)));
        return new Parents(gymId, programId);
    }

    private static PushChange create(SyncResourceType type, Map<String, Object> values) {
        return new PushChange(type, UUID.randomUUID(), CREATE, null, values);
    }

    /** Builds a map from alternating names and values. The values may be null. */
    private static Map<String, Object> values(Object... namesAndValues) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            values.put((String) namesAndValues[i], namesAndValues[i + 1]);
        }
        return values;
    }

    private record Parents(UUID gymId, UUID programId) {}
}
