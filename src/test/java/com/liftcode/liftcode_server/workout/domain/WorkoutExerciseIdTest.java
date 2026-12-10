package com.liftcode.liftcode_server.workout.domain;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
@DisplayName("WorkoutExercise ID 계산")
class WorkoutExerciseIdTest {

    @Autowired
    private EntityManager em;

    @ParameterizedTest
    @CsvSource({
            "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07, bench-press",
            "5c2e8a41-7d3f-4b96-a1e0-2f4d6b8c9e07, barbell-squat",
            "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d, bench-press",
            "0b7f3d52-8c1e-4f6a-9d2b-3e4c5a6b7c8d, 벤치프레스",
    })
    @DisplayName("DB 의 check 제약이 계산하는 md5(workout_id || ':workout_exercises:' || exercise_key)::uuid 와 같은 ID 를 만든다")
    void matchDatabaseDerivation(UUID workoutId, String exerciseKey) {
        String expected = (String) em.createNativeQuery("""
                        select cast(cast(md5(cast(:workoutId as uuid)::text || ':workout_exercises:' || :exerciseKey) as uuid) as text)
                        """)
                .setParameter("workoutId", workoutId.toString())
                .setParameter("exerciseKey", exerciseKey)
                .getSingleResult();

        assertThat(WorkoutExercise.idOf(workoutId, exerciseKey)).isEqualTo(UUID.fromString(expected));
    }
}
