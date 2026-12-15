package com.liftcode.liftcode_server.sync.service.pull;

import com.liftcode.liftcode_server.common.domain.WeightUnit;
import com.liftcode.liftcode_server.exercise.dto.ExerciseNoteState;
import com.liftcode.liftcode_server.exercise.domain.TrackingType;
import com.liftcode.liftcode_server.gym.domain.WeightMethod;
import com.liftcode.liftcode_server.gym.dto.GymEquipmentWeightSettingState;
import com.liftcode.liftcode_server.gym.dto.GymState;
import com.liftcode.liftcode_server.log.dto.RestLogState;
import com.liftcode.liftcode_server.log.dto.WorkoutLogState;
import com.liftcode.liftcode_server.program.dto.ProgramItemState;
import com.liftcode.liftcode_server.program.dto.ProgramState;
import com.liftcode.liftcode_server.sync.dto.pull.PullChange;
import com.liftcode.liftcode_server.sync.dto.pull.PullOperation;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.pull.PullResponse;
import com.liftcode.liftcode_server.sync.service.SyncPullTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import com.liftcode.liftcode_server.workout.dto.WorkoutExerciseState;
import com.liftcode.liftcode_server.workout.dto.WorkoutSetState;
import com.liftcode.liftcode_server.workout.dto.WorkoutState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.EXERCISE_NOTE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM_EQUIPMENT_WEIGHT_SETTING;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.REST_LOG;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_LOG;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@DisplayName("pull")
class SyncPullTest extends SyncPullTestSupport {

    private static final Instant DELETED_AT = Instant.parse("2026-12-08T10:00:00Z");

    @Autowired
    private JsonMapper jsonMapper;

    @Test
    @DisplayName("커서 뒤에 항목이 없으면 빈 operations 와 resources, 요청한 커서를 lastSequence 로 돌려준다")
    void returnNothingAfterLatestCursor() {
        User user = newUser();
        long created = pushed(user, programCreate(programValues("ProgramA")));

        PullResponse response = pull(user, UUID.randomUUID(), created);

        assertThat(response.operations()).isEmpty();
        assertThat(response.resources()).isEmpty();
        assertThat(response.lastSequence()).isEqualTo(created);
    }

    @Test
    @DisplayName("커서 뒤의 항목만 sequence 순서대로 기록된 변경과 함께 돌려주고, 마지막 sequence 를 lastSequence 로 돌려준다")
    void returnEntriesAfterCursorInOrder() {
        User user = newUser();
        UUID programA = UUID.randomUUID();
        UUID programB = UUID.randomUUID();
        long createdA = pushed(user, programCreate(programA, programValues("ProgramA")));
        long renamedA = pushed(user, programUpdate(programA, 0, programValues("Renamed")));
        long createdB = pushed(user, programCreate(programB, programValues("ProgramB")));

        PullResponse response = pull(user, UUID.randomUUID(), createdA);

        assertThat(response.operations()).extracting(PullOperation::sequence).containsExactly(renamedA, createdB);
        assertThat(response.operations().get(0).changes())
                .containsExactly(new PullChange(PROGRAM, programA, UPDATE, 1, Map.of("name", "Renamed")));
        assertThat(response.operations().get(1).changes())
                .containsExactly(new PullChange(PROGRAM, programB, CREATE, 0, programValues("ProgramB")));
        assertThat(response.lastSequence()).isEqualTo(createdB);
    }

    @Test
    @DisplayName("커서가 0 이면 사용자의 전체 기록을 돌려준다")
    void returnWholeHistoryFromZero() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        long created = pushed(user, programCreate(programId, programValues("ProgramA")));
        long renamed = pushed(user, programUpdate(programId, 0, programValues("Renamed")));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.operations()).extracting(PullOperation::sequence).containsExactly(created, renamed);
    }

    @Test
    @DisplayName("다른 사용자의 항목은 돌려주지 않는다")
    void excludeOtherUsersEntries() {
        User user = newUser();
        User other = newUser();
        long own = pushed(user, programCreate(programValues("Mine")));
        pushed(other, programCreate(programValues("Theirs")));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.operations()).extracting(PullOperation::sequence).containsExactly(own);
        assertThat(response.lastSequence()).isEqualTo(own);
    }

    @Test
    @DisplayName("요청한 기기가 만든 operation 도 operationId 와 deviceId 를 담아 돌려준다")
    void includeOwnDeviceOperation() {
        User user = newUser();
        UUID deviceId = UUID.randomUUID();
        long created = pushFrom(user, deviceId, Instant.now(), programCreate(programValues("ProgramA")));
        UUID operationId = syncChangeLogRepository.findById(created).orElseThrow().getOperationId();

        PullResponse response = pull(user, deviceId, 0L);

        PullOperation operation = response.operations().get(0);
        assertThat(operation.operationId()).isEqualTo(operationId);
        assertThat(operation.deviceId()).isEqualTo(deviceId);
    }

    @Test
    @DisplayName("만든 뒤 수정한 Program 은 operation 두 개와 현재 이름과 버전을 담은 상태 하나로 돌려준다")
    void returnOneCurrentStatePerResource() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        pushed(user, programCreate(programId, programValues("ProgramA")));
        pushed(user, programUpdate(programId, 0, programValues("Renamed")));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.operations()).hasSize(2);
        assertThat(response.resources()).containsExactly(PullResource.existing(
                PROGRAM, programId, 1, new ProgramState("Renamed", Instant.parse(STARTED_AT))));
    }

    @Test
    @DisplayName("Program 과 함께 만든 아이템은 Program 상태 다음에 programId 와 sortKey 를 담은 상태로 돌려준다")
    void returnProgramItemState() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        pushed(user,
                programItemCreate(itemId, programId, "V0"),
                programCreate(programId, programValues("ProgramA")));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).containsExactly(
                PullResource.existing(PROGRAM, programId, 0, new ProgramState("ProgramA", Instant.parse(STARTED_AT))),
                PullResource.existing(PROGRAM_ITEM, itemId, 0, new ProgramItemState(programId, "V0")));
    }

    @Test
    @DisplayName("아이템의 Workout 은 아이템 상태 다음에 programItemId 와 name 을 담은 상태로 돌려준다")
    void returnWorkoutState() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID workoutId = UUID.randomUUID();
        pushed(user,
                workoutCreate(workoutId, itemId, "Push"),
                programItemCreate(itemId, programId, "V0"),
                programCreate(programId, programValues("ProgramA")));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).containsExactly(
                PullResource.existing(PROGRAM, programId, 0, new ProgramState("ProgramA", Instant.parse(STARTED_AT))),
                PullResource.existing(PROGRAM_ITEM, itemId, 0, new ProgramItemState(programId, "V0")),
                PullResource.existing(WORKOUT, workoutId, 0, new WorkoutState(itemId, "Push")));
    }

    @Test
    @DisplayName("삭제된 Program 은 DELETE 의 버전과 그 operation 의 occurredAt 을 담고 state 없이 돌려준다")
    void returnDeletedStateFromDelete() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        long created = pushed(user, programCreate(programId, programValues("ProgramA")));
        pushFrom(user, UUID.randomUUID(), DELETED_AT, programDelete(programId, 0));

        PullResponse response = pull(user, UUID.randomUUID(), created);

        assertThat(response.resources()).containsExactly(PullResource.deleted(PROGRAM, programId, 1, DELETED_AT));
    }

    @Test
    @DisplayName("커서 뒤에 만들고 삭제한 Program 은 operation 두 개와 삭제된 상태 하나만 돌려준다")
    void returnOnlyDeletedStateForCreatedAndDeleted() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        pushed(user, programCreate(programId, programValues("ProgramA")));
        pushFrom(user, UUID.randomUUID(), DELETED_AT, programDelete(programId, 0));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.operations())
                .flatExtracting(PullOperation::changes)
                .extracting(PullChange::changeKind)
                .containsExactly(CREATE, DELETE);
        assertThat(response.resources()).containsExactly(PullResource.deleted(PROGRAM, programId, 1, DELETED_AT));
    }

    @Test
    @DisplayName("Program 과 함께 지워진 아이템은 operation 에는 남지만 상태 없이 건너뛰고, Program 의 삭제된 상태만 돌려준다")
    void skipItemDeletedWithProgram() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        pushed(user,
                programCreate(programId, programValues("ProgramA")),
                programItemCreate(itemId, programId, "V0"));
        pushFrom(user, UUID.randomUUID(), DELETED_AT, programDelete(programId, 0));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.operations())
                .flatExtracting(PullOperation::changes)
                .extracting(PullChange::resourceType, PullChange::changeKind)
                .containsExactly(tuple(PROGRAM, CREATE), tuple(PROGRAM_ITEM, CREATE), tuple(PROGRAM, DELETE));
        assertThat(response.resources()).containsExactly(PullResource.deleted(PROGRAM, programId, 1, DELETED_AT));
    }

    @Test
    @DisplayName("Workout 의 운동은 Workout 상태 다음에 workoutId, exerciseKey, sortKey, supersetWith 를 담아 돌려준다")
    void returnWorkoutExerciseState() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID workoutId = UUID.randomUUID();
        UUID exerciseId = UUID.randomUUID();
        pushed(user,
                programCreate(programId, programValues("ProgramA")),
                programItemCreate(itemId, programId, "V0"),
                workoutCreate(workoutId, itemId, "Push"),
                workoutExerciseCreate(exerciseId, workoutId, "barbell_bench_press", "V0"));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).endsWith(
                PullResource.existing(WORKOUT, workoutId, 0, new WorkoutState(itemId, "Push")),
                PullResource.existing(WORKOUT_EXERCISE, exerciseId, 0,
                        new WorkoutExerciseState(workoutId, "barbell_bench_press", "V0", SupersetPartner.NONE)));
    }

    @Test
    @DisplayName("운동의 세트는 운동 상태 다음에 부모와 null 인 목표까지 모든 값을 담아 돌려준다")
    void returnWorkoutSetState() {
        User user = newUser();
        UUID exerciseId = givenWorkoutExercise(user, givenWorkout(user, "Push"), "barbell_bench_press", "V0");
        UUID drop = UUID.randomUUID();
        UUID dropChild = UUID.randomUUID();
        pushed(user,
                workoutSetCreate(drop, workoutSetValues(exerciseId, null, "V0", SetType.DROP, 8, 10)),
                workoutSetCreate(dropChild, workoutSetValues(exerciseId, drop, "k0", SetType.DROP, 6, 8)));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).endsWith(
                PullResource.existing(WORKOUT_SET, drop, 0,
                        new WorkoutSetState(exerciseId, null, "V0", SetType.DROP, 8, 10, null, null)),
                PullResource.existing(WORKOUT_SET, dropChild, 0,
                        new WorkoutSetState(exerciseId, drop, "k0", SetType.DROP, 6, 8, null, null)));
    }

    @Test
    @DisplayName("따로 지운 Workout 은 DELETE 의 버전과 occurredAt 을 담고 state 없이 돌려주며, 아이템은 그대로 돌려준다")
    void returnDeletedWorkout() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID workoutId = UUID.randomUUID();
        pushed(user,
                programCreate(programId, programValues("ProgramA")),
                programItemCreate(itemId, programId, "V0"),
                workoutCreate(workoutId, itemId, "Push"));
        pushFrom(user, UUID.randomUUID(), DELETED_AT, workoutDelete(workoutId, 0));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).containsExactly(
                PullResource.existing(PROGRAM, programId, 0, new ProgramState("ProgramA", Instant.parse(STARTED_AT))),
                PullResource.existing(PROGRAM_ITEM, itemId, 0, new ProgramItemState(programId, "V0")),
                PullResource.deleted(WORKOUT, workoutId, 1, DELETED_AT));
    }

    @Test
    @DisplayName("Program 과 함께 지워진 Workout 도 상태 없이 건너뛴다")
    void skipWorkoutDeletedWithProgram() {
        User user = newUser();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        pushed(user,
                programCreate(programId, programValues("ProgramA")),
                programItemCreate(itemId, programId, "V0"),
                workoutCreate(UUID.randomUUID(), itemId, "Push"));
        pushFrom(user, UUID.randomUUID(), DELETED_AT, programDelete(programId, 0));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.operations())
                .flatExtracting(PullOperation::changes)
                .extracting(PullChange::resourceType, PullChange::changeKind)
                .containsExactly(
                        tuple(PROGRAM, CREATE), tuple(PROGRAM_ITEM, CREATE), tuple(WORKOUT, CREATE), tuple(PROGRAM, DELETE));
        assertThat(response.resources()).containsExactly(PullResource.deleted(PROGRAM, programId, 1, DELETED_AT));
    }

    @Test
    @DisplayName("JSON 에서 삭제된 상태는 state 키가 없고, 남아 있는 상태는 deletedAt 을 null 로 담는다")
    void serializeDeletedStateWithoutStateKey() {
        JsonNode deleted = jsonMapper.valueToTree(PullResource.deleted(PROGRAM, UUID.randomUUID(), 1, DELETED_AT));
        JsonNode existing = jsonMapper.valueToTree(PullResource.existing(
                PROGRAM, UUID.randomUUID(), 0, new ProgramState("ProgramA", Instant.parse(STARTED_AT))));

        assertThat(deleted.has("state")).isFalse();
        assertThat(deleted.get("deletedAt").asString()).isEqualTo("2026-12-08T10:00:00Z");
        assertThat(existing.has("deletedAt")).isTrue();
        assertThat(existing.get("deletedAt").isNull()).isTrue();
        assertThat(existing.get("state").get("name").asString()).isEqualTo("ProgramA");
    }

    @Test
    @DisplayName("기기의 마지막 pull 로 보낸 마지막 sequence 가 아니라 요청한 커서를 기록한다")
    void recordRequestedCursor() {
        User user = newUser();
        UUID deviceId = UUID.randomUUID();
        long created = pushed(user, programCreate(programValues("ProgramA")));
        pushed(user, programCreate(programValues("ProgramB")));

        pull(user, deviceId, created);

        assertThat(findDeviceState(user, deviceId).getLastPulledSequence()).isEqualTo(created);
    }

    @Test
    @DisplayName("비운 운동 노트는 null 인 note 와 exerciseKey 를 담아 돌려준다")
    void returnClearedExerciseNoteState() {
        User user = newUser();
        UUID noteId = UUID.randomUUID();
        pushed(user, exerciseNoteCreate(noteId, "plank", "Brace the core"));
        pushed(user, exerciseNoteUpdate(noteId, 0, null));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).containsExactly(
                PullResource.existing(EXERCISE_NOTE, noteId, 1, new ExerciseNoteState("plank", null)));
    }

    @Test
    @DisplayName("헬스장과 무게 설정은 정렬한 ID 와 위치 순서의 구간을 담아 돌려준다")
    void returnGymAndWeightSettingStates() {
        User user = newUser();
        UUID gymId = UUID.randomUUID();
        UUID settingId = UUID.randomUUID();
        pushed(user,
                gymCreate(gymId, gymValues("Home", List.of("dumbbells", "barbell"), List.of("barbell_bench_press"))),
                weightSettingCreate(settingId, gymId, "dumbbells", weightSettingValues("RANGE", "KG", null,
                        List.of(range(3, 12.5, 30.0, 2.5), range(0, 2.0, 10.0, 1.0)), List.of())));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).containsExactlyInAnyOrder(
                PullResource.existing(GYM, gymId, 0,
                        new GymState("Home", List.of("barbell", "dumbbells"), List.of("barbell_bench_press"))),
                PullResource.existing(GYM_EQUIPMENT_WEIGHT_SETTING, settingId, 0, new GymEquipmentWeightSettingState(
                        gymId, "dumbbells", WeightMethod.RANGE, WeightUnit.KG, WeightUnit.KG, null,
                        List.of(new GymEquipmentWeightSettingState.Range(0, 2.0, 10.0, 1.0),
                                new GymEquipmentWeightSettingState.Range(3, 12.5, 30.0, 2.5)),
                        List.of())));
    }

    @Test
    @DisplayName("헬스장을 지우면 함께 지워진 무게 설정은 돌려주지 않는다")
    void returnDeletedGymOnly() {
        User user = newUser();
        UUID gymId = UUID.randomUUID();
        UUID settingId = UUID.randomUUID();
        pushed(user,
                gymCreate(gymId, gymValues("Home", List.of("barbell"), List.of())),
                weightSettingCreate(settingId, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0))));
        pushFrom(user, UUID.randomUUID(), DELETED_AT, gymDelete(gymId, 0));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).containsExactly(PullResource.deleted(GYM, gymId, 1, DELETED_AT));
    }

    @Test
    @DisplayName("운동 기록은 운동과 세트를 순서대로 담아 버전 0 으로 돌려준다")
    void returnWorkoutLogState() {
        User user = newUser();
        UUID logId = UUID.randomUUID();
        UUID benchId = UUID.randomUUID();
        UUID plankId = UUID.randomUUID();
        UUID dropId = UUID.randomUUID();
        UUID dropAfterId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        Map<String, Object> values = withProgram(workoutLogValues("Push Day", List.of(
                exerciseLogValues(benchId, "barbell_bench_press", "WEIGHT_REPS", List.of(
                        setLogValues(dropId, null, "DROP", 50.0, 10),
                        setLogValues(dropAfterId, dropId, "DROP", 40.0, 8))),
                exerciseLogValues(plankId, "plank", "TIME", List.of()))), programId, itemId, "PPL", 0);
        pushed(user, workoutLogCreate(logId, values));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).containsExactly(PullResource.existing(WORKOUT_LOG, logId, 0, new WorkoutLogState(
                UUID.fromString((String) values.get("sourceWorkoutId")), "Push Day",
                Instant.parse("2026-12-12T09:00:00Z"), Instant.parse("2026-12-12T10:05:00Z"), 3600, "",
                programId, itemId, "PPL", 0,
                List.of(
                        new WorkoutLogState.ExerciseState(benchId, "barbell_bench_press", TrackingType.WEIGHT_REPS, false, List.of(
                                new WorkoutLogState.SetState(dropId, null, SetType.DROP, 50.0, WeightUnit.KG, 10, null, null, null),
                                new WorkoutLogState.SetState(dropAfterId, dropId, SetType.DROP, 40.0, WeightUnit.KG, 8, null, null, null))),
                        new WorkoutLogState.ExerciseState(plankId, "plank", TrackingType.TIME, false, List.of())))));
    }

    @Test
    @DisplayName("운동 기록과 휴식 기록을 함께 받으면 각자의 값으로 버전 0 을 돌려준다")
    void returnRestLogState() {
        User user = newUser();
        UUID workoutLogId = UUID.randomUUID();
        UUID restLogId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        pushed(user,
                workoutLogCreate(workoutLogId, workoutLogValues("Push Day", List.of())),
                restLogCreate(restLogId, restLogValues(programId, itemId, "PPL", 3)));

        PullResponse response = pull(user, UUID.randomUUID(), 0L);

        assertThat(response.resources()).hasSize(2).contains(PullResource.existing(REST_LOG, restLogId, 0,
                new RestLogState(Instant.parse("2026-12-13T09:00:00Z"), programId, itemId, "PPL", 3)));
    }
}
