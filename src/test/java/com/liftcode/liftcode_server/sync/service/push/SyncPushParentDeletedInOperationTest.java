package com.liftcode.liftcode_server.sync.service.push;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import com.liftcode.liftcode_server.workout.domain.SetType;
import com.liftcode.liftcode_server.workout.domain.SupersetPartner;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GYM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.PROGRAM;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_EXERCISE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.WORKOUT_SET;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

@DisplayName("한 operation 에서 지운 부모의 자식에 대한 변경 push")
class SyncPushParentDeletedInOperationTest extends SyncPushTestSupport {

    @Test
    @DisplayName("헬스장을 지우는 operation 의 설정 수정과 삭제는 건너뛰고 헬스장의 DELETE 만 기록한다")
    void skipSettingChangesOfDeletedGym() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID barbellId = givenWeightSetting(user, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0)));
        UUID dumbbellsId = givenWeightSetting(user, gymId, "dumbbells", rangeValues(List.of(range(0, 2.0, 10.0, 1.0))));

        PushResponse response = push(user,
                weightSettingUpdate(barbellId, 0, barAndPlatesValues(15.0, List.of(20.0))),
                weightSettingDelete(dumbbellsId, 0),
                gymDelete(gymId, 0));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(gymRepository.findById(gymId)).isEmpty();
        assertThat(gymEquipmentWeightSettingRepository.findById(barbellId)).isEmpty();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(GYM, gymId, DELETE, 1, null));
    }

    @Test
    @DisplayName("헬스장을 지우는 operation 에서 그 헬스장에 만드는 설정은 건너뛴다")
    void skipSettingCreateUnderDeletedGym() {
        User user = newUser();
        UUID gymId = givenGym(user);
        UUID settingId = UUID.randomUUID();

        PushResponse response = push(user,
                gymDelete(gymId, 0),
                weightSettingCreate(settingId, gymId, "barbell", barAndPlatesValues(20.0, List.of(20.0))));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(gymEquipmentWeightSettingRepository.findById(settingId)).isEmpty();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(GYM, gymId, DELETE, 1, null));
    }

    @Test
    @DisplayName("저장된 적 없는 헬스장에 만드는 설정은 operation 에 삭제가 있어도 거부한다")
    void rejectSettingCreateUnderGymNeverStored() {
        User user = newUser();
        UUID otherGymId = givenGym(user);

        assertThatThrownBy(() -> push(user,
                gymDelete(otherGymId, 0),
                weightSettingCreate(UUID.randomUUID(), UUID.randomUUID(), "barbell",
                        barAndPlatesValues(20.0, List.of(20.0)))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Gym not found");
    }

    @Test
    @DisplayName("프로그램을 지우는 operation 은 그 아래 아이템, 워크아웃, 운동, 세트의 변경을 모두 건너뛴다")
    void skipChangesBelowDeletedProgram() {
        User user = newUser();
        UUID programId = givenProgram(user, "ProgramA");
        UUID itemId = givenProgramItem(user, programId, "V0");
        UUID workoutId = givenWorkout(user, itemId, "Push");
        UUID exerciseId = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");
        UUID setId = givenWorkoutSet(user, exerciseId, "V0");

        PushResponse response = push(user,
                programItemUpdate(itemId, 0, Map.of("sortKey", "V1")),
                workoutUpdate(workoutId, 0, Map.of("name", "Pull")),
                workoutExerciseUpdate(exerciseId, 0,
                        workoutExerciseUpdateValues("barbell_back_squat", "V1", SupersetPartner.NONE)),
                workoutSetUpdate(setId, 0, workoutSetUpdateValues(null, "V1", SetType.WORKING, 5, 6)),
                workoutSetCreate(UUID.randomUUID(), workoutSetValues(exerciseId, null, "V2", SetType.WORKING, 8, 10)),
                programDelete(programId, 0));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(programRepository.findById(programId)).isEmpty();
        assertThat(workoutSetRepository.findById(setId)).isEmpty();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(PROGRAM, programId, DELETE, 1, null));
    }

    @Test
    @DisplayName("운동을 지우는 operation 은 그 운동의 세트 변경을 건너뛰고, 다른 운동의 변경은 적용한다")
    void skipSetChangesOfDeletedExercise() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID deletedId = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");
        UUID keptId = givenWorkoutExercise(user, workoutId, "barbell_back_squat", "V1");
        UUID deletedSetId = givenWorkoutSet(user, deletedId, "V0");
        UUID keptSetId = givenWorkoutSet(user, keptId, "V0");

        PushResponse response = push(user,
                workoutExerciseDelete(deletedId, 0),
                workoutSetDelete(deletedSetId, 0),
                workoutSetUpdate(keptSetId, 0, workoutSetUpdateValues(null, "V0", SetType.WORKING, 5, 6)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(findWorkoutSet(keptSetId).getTargetRepsMin()).isEqualTo(5);
        assertThat(loggedChanges(response)).extracting(SyncChange::resourceType, SyncChange::resourceId)
                .containsExactly(
                        tuple(WORKOUT_EXERCISE, deletedId),
                        tuple(WORKOUT_SET, keptSetId));
    }

    @Test
    @DisplayName("드롭 세트 그룹의 첫 세트를 지우는 operation 은 그룹 안 세트의 수정을 건너뛴다")
    void skipChangesInDeletedSetGroup() {
        User user = newUser();
        UUID workoutId = givenWorkout(user, "Push");
        UUID exerciseId = givenWorkoutExercise(user, workoutId, "barbell_bench_press", "V0");
        UUID firstId = givenWorkoutSet(user, exerciseId, null, "V0", SetType.DROP);
        UUID childId = givenWorkoutSet(user, exerciseId, firstId, "V1", SetType.DROP);

        PushResponse response = push(user,
                workoutSetDelete(firstId, 0),
                workoutSetUpdate(childId, 0, workoutSetUpdateValues(firstId, "V1", SetType.DROP, 5, 6)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(workoutSetRepository.findById(childId)).isEmpty();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(WORKOUT_SET, firstId, DELETE, 1, null));
    }
}
