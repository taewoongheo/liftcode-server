package com.liftcode.liftcode_server.workout.validation;

import com.liftcode.liftcode_server.workout.validation.ExerciseLineup.Slot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.workout.domain.SupersetPartner.NEXT;
import static com.liftcode.liftcode_server.workout.domain.SupersetPartner.NONE;
import static com.liftcode.liftcode_server.workout.domain.SupersetPartner.PREVIOUS;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("워크아웃 운동 목록의 규칙")
class ExerciseLineupTest {

    private final UUID e1 = UUID.randomUUID();
    private final UUID e2 = UUID.randomUUID();
    private final UUID e3 = UUID.randomUUID();

    @Test
    @DisplayName("서로 다른 운동과 붙어 있는 슈퍼셋 한 쌍은 규칙을 지킨다")
    void keepRules() {
        ExerciseLineup lineup = new ExerciseLineup(List.of(
                new Slot(e3, "squat", "k0", NONE),
                new Slot(e1, "bench", "V0", NEXT),
                new Slot(e2, "row", "d0", PREVIOUS)));

        assertThat(lineup.repeatedExercises()).isEmpty();
        assertThat(lineup.brokenSupersetLinks()).isEmpty();
    }

    @Test
    @DisplayName("같은 운동이 두 번 있으면 두 운동을 모두 담는다")
    void repeatedExercise() {
        ExerciseLineup lineup = new ExerciseLineup(List.of(
                new Slot(e1, "bench", "V0", NONE),
                new Slot(e2, "bench", "k0", NONE)));

        assertThat(lineup.repeatedExercises()).isEqualTo(Map.of("bench", List.of(e1, e2)));
    }

    @Test
    @DisplayName("슈퍼셋 쌍 사이에 다른 운동이 끼면 끊긴 연결의 운동을 담는다")
    void exerciseBetweenPair() {
        ExerciseLineup lineup = new ExerciseLineup(List.of(
                new Slot(e1, "bench", "V0", NEXT),
                new Slot(e3, "squat", "d0", NONE),
                new Slot(e2, "row", "k0", PREVIOUS)));

        assertThat(lineup.brokenSupersetLinks()).containsExactly(e1, e3, e2);
    }

    @Test
    @DisplayName("짝 없는 NEXT 는 규칙을 어긴다")
    void nextWithoutPartner() {
        ExerciseLineup lineup = new ExerciseLineup(List.of(new Slot(e1, "bench", "V0", NEXT)));

        assertThat(lineup.brokenSupersetLinks()).containsExactly(e1);
    }
}
