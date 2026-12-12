package com.liftcode.liftcode_server.workout.validation;

import com.liftcode.liftcode_server.workout.validation.ExerciseSetList.Row;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.liftcode.liftcode_server.workout.domain.SetType.DROP;
import static com.liftcode.liftcode_server.workout.domain.SetType.MYO;
import static com.liftcode.liftcode_server.workout.domain.SetType.WORKING;
import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("운동 하나의 세트 목록 규칙")
class ExerciseSetListTest {

    private final UUID working = UUID.randomUUID();
    private final UUID drop = UUID.randomUUID();
    private final UUID dropChild = UUID.randomUUID();
    private final UUID myo = UUID.randomUUID();
    private final UUID myoChild = UUID.randomUUID();

    @Test
    @DisplayName("그룹의 세트가 첫 세트 바로 뒤에 이어지면 규칙을 지킨다")
    void keepGroups() {
        ExerciseSetList setList = new ExerciseSetList(List.of(
                new Row(myoChild, myo, "e0", MYO),
                new Row(working, null, "a0", WORKING),
                new Row(drop, null, "b0", DROP),
                new Row(dropChild, drop, "c0", DROP),
                new Row(myo, null, "d0", MYO)));

        assertThat(setList.brokenSetGroups()).isEmpty();
        assertThat(setList.setIds()).containsExactly(working, drop, dropChild, myo, myoChild);
    }

    @Test
    @DisplayName("그룹 사이에 다른 세트가 끼면 그 세트, 그룹의 첫 세트, 끼어든 세트를 돌려준다")
    void setInsideGroup() {
        ExerciseSetList setList = new ExerciseSetList(List.of(
                new Row(drop, null, "a0", DROP),
                new Row(working, null, "b0", WORKING),
                new Row(dropChild, drop, "c0", DROP)));

        assertThat(setList.brokenSetGroups()).containsExactly(dropChild, drop, working);
    }

    @Test
    @DisplayName("그룹의 세트가 첫 세트와 종류가 다르면 규칙을 깬다")
    void childOfOtherType() {
        ExerciseSetList setList = new ExerciseSetList(List.of(
                new Row(drop, null, "a0", DROP),
                new Row(dropChild, drop, "b0", MYO)));

        assertThat(setList.brokenSetGroups()).containsExactly(dropChild, drop);
    }

    @Test
    @DisplayName("드롭이나 마이오가 아닌 세트는 그룹의 첫 세트가 될 수 없다")
    void parentNotDropOrMyo() {
        ExerciseSetList setList = new ExerciseSetList(List.of(
                new Row(working, null, "a0", WORKING),
                new Row(dropChild, working, "b0", WORKING)));

        assertThat(setList.brokenSetGroups()).containsExactly(dropChild, working);
    }

    @Test
    @DisplayName("부모가 목록에 없으면 그 세트만 돌려준다")
    void parentMissing() {
        ExerciseSetList setList = new ExerciseSetList(List.of(new Row(dropChild, drop, "a0", DROP)));

        assertThat(setList.brokenSetGroups()).containsExactly(dropChild);
    }
}
