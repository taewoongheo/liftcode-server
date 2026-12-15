package com.liftcode.liftcode_server.sync.service;

import com.liftcode.liftcode_server.exercise.domain.ExerciseNote;
import com.liftcode.liftcode_server.exercise.repository.ExerciseNoteRepository;
import com.liftcode.liftcode_server.gym.domain.Gym;
import com.liftcode.liftcode_server.gym.domain.GymEquipmentWeightSetting;
import com.liftcode.liftcode_server.gym.repository.GymEquipmentWeightSettingRepository;
import com.liftcode.liftcode_server.gym.repository.GymRepository;
import com.liftcode.liftcode_server.program.domain.Program;
import com.liftcode.liftcode_server.program.domain.ProgramItem;
import com.liftcode.liftcode_server.program.repository.ProgramItemRepository;
import com.liftcode.liftcode_server.program.repository.ProgramRepository;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushOperation;
import com.liftcode.liftcode_server.sync.dto.push.PushRequest;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.repository.SyncChangeLogRepository;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.user.repository.UserRepository;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.Workout;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import com.liftcode.liftcode_server.workout.domain.WorkoutSet;
import com.liftcode.liftcode_server.workout.repository.WorkoutExerciseRepository;
import com.liftcode.liftcode_server.workout.repository.WorkoutRepository;
import com.liftcode.liftcode_server.workout.repository.WorkoutSetRepository;
import jakarta.annotation.Nullable;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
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

/**
 * Shared setup and helpers for {@link SyncService#push} tests.
 * Each test runs in a transaction that is rolled back afterward.
 */
@SpringBootTest
@Transactional
public abstract class SyncPushTestSupport {

    protected static final String STARTED_AT = "2026-11-26T09:00:00Z";

    @Autowired
    protected SyncService syncService;

    @Autowired
    protected ProgramRepository programRepository;

    @Autowired
    protected ProgramItemRepository programItemRepository;

    @Autowired
    protected WorkoutRepository workoutRepository;

    @Autowired
    protected WorkoutExerciseRepository workoutExerciseRepository;

    @Autowired
    protected WorkoutSetRepository workoutSetRepository;

    @Autowired
    protected ExerciseNoteRepository exerciseNoteRepository;

    @Autowired
    protected GymRepository gymRepository;

    @Autowired
    protected GymEquipmentWeightSettingRepository gymEquipmentWeightSettingRepository;

    @Autowired
    protected SyncChangeLogRepository syncChangeLogRepository;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected EntityManager em;

    // ---- Given ----

    protected User newUser() {
        return userRepository.save(new User("tester"));
    }

    /**
     * Creates a program at version 0 and clears the persistence context,
     * so the next push reads the program from the database.
     */
    protected UUID givenProgram(User user, String name) {
        UUID programId = UUID.randomUUID();
        push(user, programCreate(programId, programValues(name)));
        flushAndClear();
        return programId;
    }

    /**
     * Creates a program item at version 0 and clears the persistence context,
     * so the next push reads the item from the database.
     */
    protected UUID givenProgramItem(User user, UUID programId, String sortKey) {
        UUID itemId = UUID.randomUUID();
        push(user, programItemCreate(itemId, programId, sortKey));
        flushAndClear();
        return itemId;
    }

    /**
     * Creates a workout at version 0 for the item and clears the persistence context,
     * so the next push reads the workout from the database.
     */
    protected UUID givenWorkout(User user, UUID itemId, String name) {
        UUID workoutId = UUID.randomUUID();
        push(user, workoutCreate(workoutId, itemId, name));
        flushAndClear();
        return workoutId;
    }

    /** Creates a workout at version 0 in a new program with one item. */
    protected UUID givenWorkout(User user, String name) {
        return givenWorkout(user, givenProgramItem(user, givenProgram(user, "ProgramA"), "V0"), name);
    }

    /**
     * Creates an exercise at version 0 in the workout and clears the persistence context,
     * so the next push reads the exercise from the database.
     */
    protected UUID givenWorkoutExercise(User user, UUID workoutId, String exerciseKey, String sortKey) {
        UUID exerciseId = UUID.randomUUID();
        push(user, workoutExerciseCreate(exerciseId, workoutId, exerciseKey, sortKey));
        flushAndClear();
        return exerciseId;
    }

    /**
     * Creates a working set of 8 to 10 reps at version 0 in the exercise and clears the persistence context,
     * so the next push reads the set from the database.
     */
    protected UUID givenWorkoutSet(User user, UUID exerciseId, String sortKey) {
        return givenWorkoutSet(user, exerciseId, null, sortKey, SetType.WORKING);
    }

    /** Creates a set of 8 to 10 reps at version 0, in the group of the parent when it is not null. */
    protected UUID givenWorkoutSet(User user, UUID exerciseId, @Nullable UUID parentId, String sortKey, SetType setType) {
        UUID setId = UUID.randomUUID();
        push(user, workoutSetCreate(setId, workoutSetValues(exerciseId, parentId, sortKey, setType, 8, 10)));
        flushAndClear();
        return setId;
    }

    /** Creates the user's note on the exercise at version 0 and clears the persistence context. */
    protected UUID givenExerciseNote(User user, String exerciseKey, @Nullable String note) {
        UUID noteId = UUID.randomUUID();
        push(user, exerciseNoteCreate(noteId, exerciseKey, note));
        flushAndClear();
        return noteId;
    }

    /**
     * Creates a gym at version 0 with the equipment and exercises and clears the persistence context,
     * so the next push reads the gym from the database.
     */
    protected UUID givenGym(User user, String name, List<String> equipmentIds, List<String> exerciseIds) {
        UUID gymId = UUID.randomUUID();
        push(user, gymCreate(gymId, gymValues(name, equipmentIds, exerciseIds)));
        flushAndClear();
        return gymId;
    }

    /** Creates a gym at version 0 with a barbell and the barbell bench press. */
    protected UUID givenGym(User user) {
        return givenGym(user, "Home", List.of("barbell"), List.of("barbell_bench_press"));
    }

    /**
     * Creates a weight setting at version 0 for the equipment and clears the persistence context,
     * so the next push reads the setting from the database.
     */
    protected UUID givenWeightSetting(User user, UUID gymId, String equipmentId, Map<String, Object> values) {
        UUID settingId = UUID.randomUUID();
        push(user, weightSettingCreate(settingId, gymId, equipmentId, values));
        flushAndClear();
        return settingId;
    }

    // ---- Requests ----

    /** Pushes one operation that contains the given changes. */
    protected PushResponse push(User user, PushChange... changes) {
        return syncService.push(user.getId(), pushRequest(changes));
    }

    /** Builds a request with one operation that contains the given changes. */
    protected static PushRequest pushRequest(PushChange... changes) {
        return new PushRequest(UUID.randomUUID(), List.of(
                new PushOperation(UUID.randomUUID(), Instant.now(), List.of(changes))));
    }

    /** Pushes one operation for each list of changes, in order, in one request. */
    @SafeVarargs
    protected final PushResponse pushOperations(User user, List<PushChange>... operations) {
        List<PushOperation> pushOperations = Arrays.stream(operations)
                .map(changes -> new PushOperation(UUID.randomUUID(), Instant.now(), changes))
                .toList();
        return syncService.push(user.getId(), new PushRequest(UUID.randomUUID(), pushOperations));
    }

    protected static PushChange programCreate(Map<String, Object> values) {
        return programCreate(UUID.randomUUID(), values);
    }

    protected static PushChange programCreate(UUID programId, Map<String, Object> values) {
        return new PushChange(PROGRAM, programId, CREATE, null, values);
    }

    protected static PushChange programUpdate(UUID programId, int baseVersion, Map<String, Object> values) {
        return new PushChange(PROGRAM, programId, UPDATE, baseVersion, values);
    }

    protected static PushChange programDelete(UUID programId, int baseVersion) {
        return new PushChange(PROGRAM, programId, DELETE, baseVersion, null);
    }

    protected static Map<String, Object> programValues(String name) {
        return Map.of("name", name, "progressStartedAt", STARTED_AT);
    }

    protected static PushChange programItemCreate(UUID itemId, UUID programId, String sortKey) {
        return new PushChange(PROGRAM_ITEM, itemId, CREATE, null, programItemValues(programId, sortKey));
    }

    protected static PushChange programItemUpdate(UUID itemId, int baseVersion, Map<String, Object> values) {
        return new PushChange(PROGRAM_ITEM, itemId, UPDATE, baseVersion, values);
    }

    protected static PushChange programItemDelete(UUID itemId, int baseVersion) {
        return new PushChange(PROGRAM_ITEM, itemId, DELETE, baseVersion, null);
    }

    protected static Map<String, Object> programItemValues(UUID programId, String sortKey) {
        return Map.of("programId", programId.toString(), "sortKey", sortKey);
    }

    protected static PushChange workoutCreate(UUID workoutId, UUID itemId, String name) {
        return new PushChange(WORKOUT, workoutId, CREATE, null, workoutValues(itemId, name));
    }

    protected static PushChange workoutUpdate(UUID workoutId, int baseVersion, Map<String, Object> values) {
        return new PushChange(WORKOUT, workoutId, UPDATE, baseVersion, values);
    }

    protected static PushChange workoutDelete(UUID workoutId, int baseVersion) {
        return new PushChange(WORKOUT, workoutId, DELETE, baseVersion, null);
    }

    protected static Map<String, Object> workoutValues(UUID itemId, String name) {
        return Map.of("programItemId", itemId.toString(), "name", name);
    }

    protected static PushChange workoutExerciseCreate(UUID exerciseId, UUID workoutId, String exerciseKey, String sortKey) {
        return new PushChange(WORKOUT_EXERCISE, exerciseId, CREATE, null,
                workoutExerciseValues(workoutId, exerciseKey, sortKey, SupersetPartner.NONE));
    }

    protected static PushChange workoutExerciseUpdate(UUID exerciseId, int baseVersion, Map<String, Object> values) {
        return new PushChange(WORKOUT_EXERCISE, exerciseId, UPDATE, baseVersion, values);
    }

    protected static PushChange workoutExerciseDelete(UUID exerciseId, int baseVersion) {
        return new PushChange(WORKOUT_EXERCISE, exerciseId, DELETE, baseVersion, null);
    }

    /** Returns every field of an exercise update. */
    protected static Map<String, Object> workoutExerciseUpdateValues(String exerciseKey, String sortKey,
                                                                     SupersetPartner supersetWith) {
        return Map.of("exerciseKey", exerciseKey, "sortKey", sortKey, "supersetWith", supersetWith.name());
    }

    protected static Map<String, Object> workoutExerciseValues(
            UUID workoutId, String exerciseKey, String sortKey, SupersetPartner supersetWith) {
        return Map.of(
                "workoutId", workoutId.toString(),
                "exerciseKey", exerciseKey,
                "sortKey", sortKey,
                "supersetWith", supersetWith.name());
    }

    protected static PushChange workoutSetCreate(UUID setId, Map<String, Object> values) {
        return new PushChange(WORKOUT_SET, setId, CREATE, null, values);
    }

    protected static PushChange workoutSetUpdate(UUID setId, int baseVersion, Map<String, Object> values) {
        return new PushChange(WORKOUT_SET, setId, UPDATE, baseVersion, values);
    }

    protected static PushChange workoutSetDelete(UUID setId, int baseVersion) {
        return new PushChange(WORKOUT_SET, setId, DELETE, baseVersion, null);
    }

    /** Returns every field of a set create, with no duration or distance target. */
    protected static Map<String, Object> workoutSetValues(UUID exerciseId, @Nullable UUID parentId, String sortKey,
                                                          SetType setType, @Nullable Integer repsMin,
                                                          @Nullable Integer repsMax) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("workoutExerciseId", exerciseId.toString());
        values.putAll(workoutSetUpdateValues(parentId, sortKey, setType, repsMin, repsMax));
        return values;
    }

    /** Returns every field of a set update, which sends all fields but its exercise, with no duration or distance. */
    protected static Map<String, Object> workoutSetUpdateValues(@Nullable UUID parentId, String sortKey, SetType setType,
                                                                @Nullable Integer repsMin, @Nullable Integer repsMax) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("parentWorkoutSetId", parentId != null ? parentId.toString() : null);
        values.put("sortKey", sortKey);
        values.put("setType", setType.name());
        values.put("targetRepsMin", repsMin);
        values.put("targetRepsMax", repsMax);
        values.put("targetDurationSeconds", null);
        values.put("targetDistance", null);
        return values;
    }

    protected static PushChange exerciseNoteCreate(UUID noteId, String exerciseKey, @Nullable String note) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("exerciseKey", exerciseKey);
        values.put("note", note);
        return new PushChange(EXERCISE_NOTE, noteId, CREATE, null, values);
    }

    protected static PushChange exerciseNoteUpdate(UUID noteId, int baseVersion, @Nullable String note) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("note", note);
        return new PushChange(EXERCISE_NOTE, noteId, UPDATE, baseVersion, values);
    }

    protected static PushChange gymCreate(UUID gymId, Map<String, Object> values) {
        return new PushChange(GYM, gymId, CREATE, null, values);
    }

    protected static PushChange gymUpdate(UUID gymId, int baseVersion, Map<String, Object> values) {
        return new PushChange(GYM, gymId, UPDATE, baseVersion, values);
    }

    protected static PushChange gymDelete(UUID gymId, int baseVersion) {
        return new PushChange(GYM, gymId, DELETE, baseVersion, null);
    }

    protected static Map<String, Object> gymValues(String name, List<String> equipmentIds, List<String> exerciseIds) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("name", name);
        values.put("equipmentIds", equipmentIds);
        values.put("exerciseIds", exerciseIds);
        return values;
    }

    /** A create sends the gym and the equipment along with every field of an update. */
    protected static PushChange weightSettingCreate(UUID settingId, UUID gymId, String equipmentId,
                                                    Map<String, Object> values) {
        Map<String, Object> createValues = new LinkedHashMap<>();
        createValues.put("gymId", gymId.toString());
        createValues.put("equipmentId", equipmentId);
        createValues.putAll(values);
        return new PushChange(GYM_EQUIPMENT_WEIGHT_SETTING, settingId, CREATE, null, createValues);
    }

    protected static PushChange weightSettingUpdate(UUID settingId, int baseVersion, Map<String, Object> values) {
        return new PushChange(GYM_EQUIPMENT_WEIGHT_SETTING, settingId, UPDATE, baseVersion, values);
    }

    protected static PushChange weightSettingDelete(UUID settingId, int baseVersion) {
        return new PushChange(GYM_EQUIPMENT_WEIGHT_SETTING, settingId, DELETE, baseVersion, null);
    }

    /** The values of a bar and plates setting in kilograms, with no ranges. */
    protected static Map<String, Object> barAndPlatesValues(double barWeight, List<Double> plates) {
        return weightSettingValues("BAR_AND_PLATES", "KG", barWeight, List.of(), plates);
    }

    /** The values of a range setting in kilograms, with no bar or plates. */
    protected static Map<String, Object> rangeValues(List<Map<String, Object>> ranges) {
        return weightSettingValues("RANGE", "KG", null, ranges, List.of());
    }

    /** Every field of an update. The ranges and the bar use the same unit. */
    protected static Map<String, Object> weightSettingValues(String activeWeightMethod, String unit,
                                                             @Nullable Double barWeight,
                                                             List<Map<String, Object>> ranges, List<Double> plates) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("activeWeightMethod", activeWeightMethod);
        values.put("rangeUnit", unit);
        values.put("barUnit", unit);
        values.put("barWeight", barWeight);
        values.put("ranges", ranges);
        values.put("plateDenominations", plates);
        return values;
    }

    protected static Map<String, Object> range(int position, double minWeight, double maxWeight, double increment) {
        Map<String, Object> range = new LinkedHashMap<>();
        range.put("position", position);
        range.put("minWeight", minWeight);
        range.put("maxWeight", maxWeight);
        range.put("increment", increment);
        return range;
    }

    protected static PushChange workoutLogCreate(UUID logId, Map<String, Object> values) {
        return new PushChange(WORKOUT_LOG, logId, CREATE, null, values);
    }

    protected static PushChange restLogCreate(UUID logId, Map<String, Object> values) {
        return new PushChange(REST_LOG, logId, CREATE, null, values);
    }

    /** The values of a rest log completed on 2026-12-13. */
    protected static Map<String, Object> restLogValues(UUID programId, UUID itemId, String programName, int position) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("completedAt", "2026-12-13T09:00:00Z");
        values.put("programId", programId.toString());
        values.put("programItemId", itemId.toString());
        values.put("programNameSnapshot", programName);
        values.put("itemPositionSnapshot", position);
        return values;
    }

    /** The values of a workout log outside a program, completed on 2026-12-12. */
    protected static Map<String, Object> workoutLogValues(String name, List<Map<String, Object>> exerciseList) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("sourceWorkoutId", UUID.randomUUID().toString());
        values.put("workoutNameSnapshot", name);
        values.put("startedAt", "2026-12-12T09:00:00Z");
        values.put("completedAt", "2026-12-12T10:05:00Z");
        values.put("durationSeconds", 3600);
        values.put("notes", "");
        values.put("programId", null);
        values.put("programItemId", null);
        values.put("programNameSnapshot", null);
        values.put("itemPositionSnapshot", null);
        values.put("exerciseList", exerciseList);
        return values;
    }

    /** Returns the values with the program item the workout was completed from. */
    protected static Map<String, Object> withProgram(Map<String, Object> values, UUID programId, UUID programItemId,
                                                     String programName, int itemPosition) {
        Map<String, Object> withProgram = new LinkedHashMap<>(values);
        withProgram.put("programId", programId.toString());
        withProgram.put("programItemId", programItemId.toString());
        withProgram.put("programNameSnapshot", programName);
        withProgram.put("itemPositionSnapshot", itemPosition);
        return withProgram;
    }

    protected static Map<String, Object> exerciseLogValues(UUID exerciseId, String exerciseKey, String trackingType,
                                                           List<Map<String, Object>> setList) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("id", exerciseId.toString());
        values.put("exerciseKey", exerciseKey);
        values.put("trackingType", trackingType);
        values.put("supersetWithNext", false);
        values.put("setList", setList);
        return values;
    }

    /** A set in kilograms with weight and reps, and no RIR, duration or distance. */
    protected static Map<String, Object> setLogValues(UUID setId, @Nullable UUID parentSetLogId, String setType,
                                                      @Nullable Double weight, @Nullable Integer reps) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("id", setId.toString());
        values.put("parentSetLogId", parentSetLogId == null ? null : parentSetLogId.toString());
        values.put("setType", setType);
        values.put("actualWeight", weight);
        values.put("actualWeightUnit", "KG");
        values.put("actualReps", reps);
        values.put("actualRir", null);
        values.put("actualDurationSeconds", null);
        values.put("actualDistance", null);
        return values;
    }

    // ---- Reads ----

    /** Writes pending changes and clears the persistence context, as if the next push were a separate request. */
    protected void flushAndClear() {
        em.flush();
        em.clear();
    }

    protected ExerciseNote findExerciseNote(UUID noteId) {
        return exerciseNoteRepository.findById(noteId).orElseThrow();
    }

    protected Gym findGym(UUID gymId) {
        return gymRepository.findById(gymId).orElseThrow();
    }

    protected GymEquipmentWeightSetting findWeightSetting(UUID settingId) {
        return gymEquipmentWeightSettingRepository.findById(settingId).orElseThrow();
    }

    protected Program findProgram(UUID programId) {
        return programRepository.findById(programId).orElseThrow();
    }

    protected ProgramItem findProgramItem(UUID itemId) {
        return programItemRepository.findById(itemId).orElseThrow();
    }

    protected Workout findWorkout(UUID workoutId) {
        return workoutRepository.findById(workoutId).orElseThrow();
    }

    protected WorkoutExercise findWorkoutExercise(UUID exerciseId) {
        return workoutExerciseRepository.findById(exerciseId).orElseThrow();
    }

    protected WorkoutSet findWorkoutSet(UUID setId) {
        return workoutSetRepository.findById(setId).orElseThrow();
    }

    /** Returns the changes recorded for the first operation of the response. */
    protected List<SyncChange> loggedChanges(PushResponse response) {
        Long sequence = response.results().get(0).sequence();
        return syncChangeLogRepository.findById(sequence).orElseThrow().getChanges();
    }

    /** Counts only this user's rows, so other data in the development database does not affect the result. */
    protected long programCount(User user) {
        return em.createQuery("select count(p) from Program p where p.user.id = :userId", Long.class)
                .setParameter("userId", user.getId())
                .getSingleResult();
    }

    /** Counts only this user's rows, so other data in the development database does not affect the result. */
    protected long changeLogCount(User user) {
        return em.createQuery("select count(l) from SyncChangeLog l where l.user.id = :userId", Long.class)
                .setParameter("userId", user.getId())
                .getSingleResult();
    }
}
