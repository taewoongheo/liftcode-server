package com.liftcode.liftcode_server.sync.service.push.workoutlog;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.exercise.domain.TrackingType;
import com.liftcode.liftcode_server.log.domain.ExerciseLog;
import com.liftcode.liftcode_server.log.domain.SetLog;
import com.liftcode.liftcode_server.log.domain.WorkoutLog;
import com.liftcode.liftcode_server.log.repository.ExerciseLogRepository;
import com.liftcode.liftcode_server.log.repository.SetLogRepository;
import com.liftcode.liftcode_server.log.repository.TrainingLogRepository;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.dto.push.ResourceVersion;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_LOG;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.CONFLICT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@DisplayName("운동 기록 생성 push")
class SyncPushWorkoutLogCreateTest extends SyncPushTestSupport {

    @Autowired
    private TrainingLogRepository trainingLogRepository;

    @Autowired
    private ExerciseLogRepository exerciseLogRepository;

    @Autowired
    private SetLogRepository setLogRepository;

    private WorkoutLog findWorkoutLog(UUID logId) {
        return (WorkoutLog) trainingLogRepository.findById(logId).orElseThrow();
    }

    @Test
    @DisplayName("기록을 만들면 운동과 세트를 보낸 순서대로 저장하고 버전 0 으로 모든 값을 기록한다")
    void createWorkoutLog() {
        User user = newUser();
        UUID logId = UUID.randomUUID();
        UUID programId = UUID.randomUUID();
        UUID itemId = UUID.randomUUID();
        UUID benchId = UUID.randomUUID();
        UUID plankId = UUID.randomUUID();
        UUID workingId = UUID.randomUUID();
        UUID dropId = UUID.randomUUID();
        UUID dropAfterId = UUID.randomUUID();
        Map<String, Object> values = withProgram(workoutLogValues("  Push Day  ", List.of(
                exerciseLogValues(benchId, "barbell_bench_press", "WEIGHT_REPS", List.of(
                        setLogValues(workingId, null, "WORKING", 60.0, 8),
                        setLogValues(dropId, null, "DROP", 50.0, 10),
                        setLogValues(dropAfterId, dropId, "DROP", 40.0, 8))),
                exerciseLogValues(plankId, "plank", "TIME", List.of()))), programId, itemId, "PPL", 2);

        PushResponse response = push(user, workoutLogCreate(logId, values));
        flushAndClear();

        PushResult result = response.results().get(0);
        assertThat(result.status()).isEqualTo(APPLIED);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_LOG, logId, 0));

        WorkoutLog log = findWorkoutLog(logId);
        assertThat(log.getUser().getId()).isEqualTo(user.getId());
        assertThat(log.getWorkoutNameSnapshot()).isEqualTo("Push Day");
        assertThat(log.getStartedAt()).isEqualTo(Instant.parse("2026-12-12T09:00:00Z"));
        assertThat(log.getDurationSeconds()).isEqualTo(3600);
        assertThat(log.getProgramId()).isEqualTo(programId);
        assertThat(log.getProgramItemId()).isEqualTo(itemId);
        assertThat(log.getProgramNameSnapshot()).isEqualTo("PPL");
        assertThat(log.getItemPositionSnapshot()).isEqualTo(2);
        assertThat(log.getCreatedAt()).isNotNull();
        assertThat(log.getExerciseLogs())
                .extracting(ExerciseLog::getId, ExerciseLog::getPosition, ExerciseLog::getExerciseKey, ExerciseLog::getTrackingType)
                .containsExactly(
                        tuple(benchId, 0, "barbell_bench_press", TrackingType.WEIGHT_REPS),
                        tuple(plankId, 1, "plank", TrackingType.TIME));
        List<SetLog> sets = log.getExerciseLogs().get(0).getSetLogs();
        assertThat(sets).extracting(SetLog::getId, SetLog::getPosition, SetLog::getSetType, SetLog::getActualWeight)
                .containsExactly(
                        tuple(workingId, 0, SetType.WORKING, 60.0),
                        tuple(dropId, 1, SetType.DROP, 50.0),
                        tuple(dropAfterId, 2, SetType.DROP, 40.0));
        assertThat(sets.get(2).getParentSetLog().getId()).isEqualTo(dropId);

        Map<String, Object> logged = loggedChanges(response).get(0).values();
        assertThat(loggedChanges(response).get(0).version()).isEqualTo(0);
        assertThat(logged).containsEntry("workoutNameSnapshot", "Push Day")
                .containsEntry("programNameSnapshot", "PPL")
                .containsEntry("itemPositionSnapshot", 2);
        assertThat((List<?>) logged.get("exerciseList")).hasSize(2);
    }

    @Test
    @DisplayName("프로그램 밖의 운동이면 프로그램 필드를 모두 null 로 저장한다")
    void createWorkoutLogOutsideProgram() {
        User user = newUser();
        UUID logId = UUID.randomUUID();

        push(user, workoutLogCreate(logId, workoutLogValues("Push Day", List.of())));
        flushAndClear();

        WorkoutLog log = findWorkoutLog(logId);
        assertThat(log.getProgramId()).isNull();
        assertThat(log.getProgramNameSnapshot()).isNull();
        assertThat(log.getExerciseLogs()).isEmpty();
    }

    @Test
    @DisplayName("같은 ID 의 기록이 이미 있으면 CONFLICT 로 응답하고 기록을 바꾸지 않는다")
    void conflictWhenLogIdExists() {
        User user = newUser();
        UUID logId = UUID.randomUUID();
        push(user, workoutLogCreate(logId, workoutLogValues("Push Day", List.of())));
        flushAndClear();

        PushResult result = push(user, workoutLogCreate(logId, workoutLogValues("Pull Day", List.of(
                exerciseLogValues(UUID.randomUUID(), "deadlift_barbell", "WEIGHT_REPS", List.of())))))
                .results().get(0);
        flushAndClear();

        assertThat(result.status()).isEqualTo(CONFLICT);
        assertThat(result.resources()).containsExactly(new ResourceVersion(WORKOUT_LOG, logId, 0));
        WorkoutLog log = findWorkoutLog(logId);
        assertThat(log.getWorkoutNameSnapshot()).isEqualTo("Push Day");
        assertThat(log.getExerciseLogs()).isEmpty();
    }

    @Test
    @DisplayName("다른 사용자의 기록 ID 로 만들면 요청을 거부한다")
    void rejectIdOfAnotherUsersLog() {
        UUID logId = UUID.randomUUID();
        push(newUser(), workoutLogCreate(logId, workoutLogValues("Push Day", List.of())));
        flushAndClear();
        User user = newUser();

        assertThatThrownBy(() -> push(user, workoutLogCreate(logId, workoutLogValues("Pull Day", List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Resource belongs to another user");
    }

    @Test
    @DisplayName("기록은 수정하거나 지울 수 없다")
    void rejectUpdateAndDelete() {
        User user = newUser();
        UUID logId = UUID.randomUUID();
        push(user, workoutLogCreate(logId, workoutLogValues("Push Day", List.of())));
        flushAndClear();

        assertThatThrownBy(() -> push(user,
                new PushChange(WORKOUT_LOG, logId, UPDATE, 0, workoutLogValues("Pull Day", List.of()))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unsupported change: WORKOUT_LOG UPDATE");
        assertThatThrownBy(() -> push(user, new PushChange(WORKOUT_LOG, logId, DELETE, 0, null)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Unsupported change: WORKOUT_LOG DELETE");
    }

    @Test
    @DisplayName("다른 기록이 쓰는 운동이나 세트 ID 로 만들면 요청을 거부한다")
    void rejectChildIdUsedByAnotherLog() {
        User user = newUser();
        UUID exerciseId = UUID.randomUUID();
        push(user, workoutLogCreate(UUID.randomUUID(), workoutLogValues("Push Day", List.of(
                exerciseLogValues(exerciseId, "plank", "TIME", List.of())))));
        flushAndClear();

        assertThatThrownBy(() -> push(user, workoutLogCreate(UUID.randomUUID(), workoutLogValues("Pull Day", List.of(
                exerciseLogValues(exerciseId, "plank", "TIME", List.of()))))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("An exercise log ID is already used by another log");
    }

    @Test
    @DisplayName("사용자를 지우면 기록과 그 운동, 세트도 함께 지운다")
    void deleteLogsWithUser() {
        User user = newUser();
        UUID logId = UUID.randomUUID();
        UUID exerciseId = UUID.randomUUID();
        UUID setId = UUID.randomUUID();
        UUID dropAfterId = UUID.randomUUID();
        push(user, workoutLogCreate(logId, workoutLogValues("Push Day", List.of(
                exerciseLogValues(exerciseId, "barbell_bench_press", "WEIGHT_REPS", List.of(
                        setLogValues(setId, null, "DROP", 50.0, 10),
                        setLogValues(dropAfterId, setId, "DROP", 40.0, 8)))))));
        flushAndClear();

        em.createNativeQuery("delete from users where id = ?").setParameter(1, user.getId()).executeUpdate();
        flushAndClear();

        assertThat(trainingLogRepository.findById(logId)).isEmpty();
        assertThat(exerciseLogRepository.findById(exerciseId)).isEmpty();
        assertThat(setLogRepository.findAllById(List.of(setId, dropAfterId))).isEmpty();
    }
}
