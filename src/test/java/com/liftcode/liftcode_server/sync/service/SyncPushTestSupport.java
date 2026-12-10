package com.liftcode.liftcode_server.sync.service;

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
import com.liftcode.liftcode_server.workout.domain.Workout;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import com.liftcode.liftcode_server.workout.domain.WorkoutExercise;
import com.liftcode.liftcode_server.workout.repository.WorkoutExerciseRepository;
import com.liftcode.liftcode_server.workout.repository.WorkoutRepository;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM_ITEM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;

/**
 * Shared setup and helpers for {@link SyncService#push} tests.
 * Each test runs in a transaction that is rolled back afterward.
 */
@SpringBootTest
@Transactional
abstract class SyncPushTestSupport {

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

    protected static Map<String, Object> workoutExerciseValues(
            UUID workoutId, String exerciseKey, String sortKey, SupersetPartner supersetWith) {
        return Map.of(
                "workoutId", workoutId.toString(),
                "exerciseKey", exerciseKey,
                "sortKey", sortKey,
                "supersetWith", supersetWith.name());
    }

    // ---- Reads ----

    /** Writes pending changes and clears the persistence context, as if the next push were a separate request. */
    protected void flushAndClear() {
        em.flush();
        em.clear();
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
