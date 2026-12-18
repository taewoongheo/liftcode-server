package com.liftcode.liftcode_server.sync.service.push.workoutlog;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_LOG;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("운동 기록 push 입력 검증")
class SyncPushWorkoutLogValidationTest extends SyncPushTestSupport {

    private User user;

    @BeforeEach
    void setUp() {
        user = newUser();
    }

    private void assertRejected(Map<String, Object> values, String message) {
        assertThatThrownBy(() -> push(user, workoutLogCreate(UUID.randomUUID(), values)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining(message);
    }

    private static Map<String, Object> with(Map<String, Object> values, String field, Object value) {
        Map<String, Object> changed = new LinkedHashMap<>(values);
        changed.put(field, value);
        return changed;
    }

    private static Map<String, Object> logWithSets(List<Map<String, Object>> sets) {
        return workoutLogValues("Push Day", List.of(
                exerciseLogValues(UUID.randomUUID(), "barbell_bench_press", "WEIGHT_REPS", sets)));
    }

    @Test
    @DisplayName("생성에 기준 버전이 있으면 거부한다")
    void rejectBaseVersionOnCreate() {
        assertThatThrownBy(() -> push(user,
                new PushChange(WORKOUT_LOG, UUID.randomUUID(), CREATE, 0, workoutLogValues("Push Day", List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("A create must not have a base version");
    }

    @Test
    @DisplayName("이름이 비었거나 40 자를 넘으면 거부한다")
    void rejectInvalidName() {
        assertRejected(workoutLogValues("   ", List.of()), "Field 'workoutNameSnapshot'");
        assertRejected(workoutLogValues("a".repeat(41), List.of()), "Field 'workoutNameSnapshot'");
    }

    @Test
    @DisplayName("끝난 시각이 시작보다 이르거나 운동 시간이 음수면 거부한다")
    void rejectInvalidTimes() {
        assertRejected(with(workoutLogValues("Push Day", List.of()), "completedAt", "2026-12-12T08:00:00Z"),
                "Field 'completedAt' must not be before 'startedAt'");
        assertRejected(with(workoutLogValues("Push Day", List.of()), "durationSeconds", -1),
                "Field 'durationSeconds'");
    }

    @Test
    @DisplayName("메모가 500 자를 넘으면 거부한다")
    void rejectLongNotes() {
        assertRejected(with(workoutLogValues("Push Day", List.of()), "notes", "a".repeat(501)), "Field 'notes'");
    }

    @Test
    @DisplayName("프로그램 필드 일부만 보내거나 위치가 음수면 거부한다")
    void rejectPartialProgram() {
        assertRejected(with(workoutLogValues("Push Day", List.of()), "programId", UUID.randomUUID().toString()),
                "must be sent together or all be null");
        assertRejected(withProgram(workoutLogValues("Push Day", List.of()), UUID.randomUUID(), UUID.randomUUID(),
                "PPL", -1), "Field 'itemPositionSnapshot'");
    }

    @Test
    @DisplayName("카탈로그에 없는 운동이나 같은 운동 ID 를 두 번 보내면 거부한다")
    void rejectInvalidExercises() {
        assertRejected(workoutLogValues("Push Day", List.of(
                exerciseLogValues(UUID.randomUUID(), "not_an_exercise", "REPS", List.of()))),
                "Exercise not in the catalog: not_an_exercise");
        UUID exerciseId = UUID.randomUUID();
        assertRejected(workoutLogValues("Push Day", List.of(
                exerciseLogValues(exerciseId, "plank", "TIME", List.of()),
                exerciseLogValues(exerciseId, "plank", "TIME", List.of()))),
                "Duplicate ID in field 'exerciseList'");
    }

    @Test
    @DisplayName("세트가 같은 운동의 앞 세트가 아닌 세트를 부모로 가리키면 거부한다")
    void rejectInvalidParent() {
        UUID firstId = UUID.randomUUID();
        UUID laterId = UUID.randomUUID();
        assertRejected(logWithSets(List.of(
                setLogValues(firstId, laterId, "DROP", 50.0, 10),
                setLogValues(laterId, null, "DROP", 40.0, 8))), "must point to an earlier set of its exercise");

        UUID otherExerciseSetId = UUID.randomUUID();
        assertRejected(workoutLogValues("Push Day", List.of(
                exerciseLogValues(UUID.randomUUID(), "barbell_bench_press", "WEIGHT_REPS", List.of(
                        setLogValues(otherExerciseSetId, null, "DROP", 50.0, 10))),
                exerciseLogValues(UUID.randomUUID(), "barbell_back_squat", "WEIGHT_REPS", List.of(
                        setLogValues(UUID.randomUUID(), otherExerciseSetId, "DROP", 80.0, 8))))),
                "must point to an earlier set of its exercise");
    }

    @Test
    @DisplayName("세트 ID 가 겹치거나 횟수, RIR, 무게가 범위를 벗어나면 거부한다")
    void rejectInvalidSets() {
        UUID setId = UUID.randomUUID();
        assertRejected(logWithSets(List.of(
                setLogValues(setId, null, "WORKING", 60.0, 8),
                setLogValues(setId, null, "WORKING", 60.0, 8))), "Duplicate ID in field 'setList'");
        assertRejected(logWithSets(List.of(setLogValues(UUID.randomUUID(), null, "WORKING", 60.0, 0))),
                "Field 'setList' has an invalid value");
        assertRejected(logWithSets(List.of(setLogValues(UUID.randomUUID(), null, "WORKING", -1.0, 8))),
                "Field 'setList' has an invalid value");
        assertRejected(logWithSets(List.of(with(setLogValues(UUID.randomUUID(), null, "WORKING", 60.0, 8),
                "actualRir", 6))), "Field 'setList' has an invalid value");
    }

    @Test
    @DisplayName("운동이 20 개를 넘거나, 한 운동의 워밍업이 아닌 세트가 20 개, 워밍업 세트가 10 개를 넘으면 거부한다")
    void rejectTooManyExercisesOrSets() {
        assertRejected(workoutLogValues("Push Day", plankLogs(21)), "Field 'exerciseList' must have at most 20 exercises");
        assertRejected(logWithSets(sets("WORKING", 21)), "must have at most 20 sets besides its warm-ups");

        UUID parentId = UUID.randomUUID();
        List<Map<String, Object>> withDrops = new ArrayList<>(sets("WORKING", 19));
        withDrops.add(setLogValues(parentId, null, "WORKING", 60.0, 8));
        withDrops.add(setLogValues(UUID.randomUUID(), parentId, "DROP", 50.0, 8));
        assertRejected(logWithSets(withDrops), "must have at most 20 sets besides its warm-ups");

        assertRejected(logWithSets(sets("WARMUP", 11)), "must have at most 10 warm-up sets");
    }

    @Test
    @DisplayName("운동 20 개, 한 운동에 워밍업이 아닌 세트 20 개와 워밍업 세트 10 개까지 받는다")
    void acceptExercisesAndSetsAtTheLimit() {
        push(user, workoutLogCreate(UUID.randomUUID(), workoutLogValues("Push Day", plankLogs(20))));

        List<Map<String, Object>> withWarmups = new ArrayList<>(sets("WARMUP", 10));
        withWarmups.addAll(sets("WORKING", 20));
        push(user, workoutLogCreate(UUID.randomUUID(), logWithSets(withWarmups)));
    }

    private static List<Map<String, Object>> plankLogs(int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> exerciseLogValues(UUID.randomUUID(), "plank", "TIME", List.of()))
                .toList();
    }

    private static List<Map<String, Object>> sets(String setType, int count) {
        return IntStream.range(0, count)
                .mapToObj(i -> setLogValues(UUID.randomUUID(), null, setType, 60.0, 8))
                .toList();
    }

    @Test
    @DisplayName("운동이나 세트의 필드가 빠지면 거부한다")
    void rejectMissingNestedField() {
        Map<String, Object> set = new LinkedHashMap<>(setLogValues(UUID.randomUUID(), null, "WORKING", 60.0, 8));
        set.remove("setType");
        assertRejected(logWithSets(List.of(set)), "Missing or invalid value for field 'setList'");

        Map<String, Object> exercise = new LinkedHashMap<>(exerciseLogValues(UUID.randomUUID(), "plank", "TIME", List.of()));
        exercise.remove("supersetWithNext");
        assertRejected(workoutLogValues("Push Day", List.of(exercise)), "Missing or invalid value for field 'exerciseList'");
    }
}
