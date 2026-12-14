package com.liftcode.liftcode_server.sync.service.push.goal;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.goal.dto.GoalState;
import com.liftcode.liftcode_server.goal.repository.GoalRepository;
import com.liftcode.liftcode_server.sync.domain.change.SyncChange;
import com.liftcode.liftcode_server.sync.dto.pull.PullRequest;
import com.liftcode.liftcode_server.sync.dto.pull.PullResource;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.dto.push.PushResponse;
import com.liftcode.liftcode_server.sync.dto.push.PushResult;
import com.liftcode.liftcode_server.sync.service.SyncPushTestSupport;
import com.liftcode.liftcode_server.user.domain.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.CREATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.DELETE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncChangeKind.UPDATE;
import static com.liftcode.liftcode_server.sync.domain.change.SyncResourceType.GOAL;
import static com.liftcode.liftcode_server.sync.dto.push.PushStatus.APPLIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("목표 push")
class SyncPushGoalTest extends SyncPushTestSupport {

    @Autowired
    private GoalRepository goalRepository;

    @Test
    @DisplayName("목표를 만들면 앱이 쓴 그대로 저장하고 기록한다")
    void createGoal() {
        User user = newUser();
        UUID goalId = UUID.randomUUID();

        PushResponse response = push(user, goalCreate(goalId, goal(100)));
        flushAndClear();

        assertThat(response.results().get(0).status()).isEqualTo(APPLIED);
        assertThat(goalRepository.findById(goalId)).isPresent();
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(GOAL, goalId, CREATE, 0, Map.of("goal", goal(100))));
    }

    @Test
    @DisplayName("다른 기기가 각각 연 목표 둘을 모두 받아들인다")
    void acceptTwoOpenGoals() {
        User user = newUser();
        push(user, goalCreate(UUID.randomUUID(), goal(100)));
        flushAndClear();

        PushResult result = push(user, goalCreate(UUID.randomUUID(), goal(120))).results().get(0);

        assertThat(result.status()).isEqualTo(APPLIED);
    }

    @Test
    @DisplayName("목표를 고치면 버전을 올리고 목표 전체를 기록한다")
    void updateGoal() {
        User user = newUser();
        UUID goalId = givenGoal(user);

        PushResponse response = push(user, new PushChange(GOAL, goalId, UPDATE, 0, Map.of("goal", goal(110))));
        flushAndClear();

        assertThat(goalRepository.findById(goalId).orElseThrow().getVersion()).isEqualTo(1);
        assertThat(loggedChanges(response)).containsExactly(
                new SyncChange(GOAL, goalId, UPDATE, 1, Map.of("goal", goal(110))));
    }

    @Test
    @DisplayName("같은 목표로 고치면 DB 의 JSON 형식이 달라도 버전을 올리지 않는다")
    void updateWithSameGoal() {
        User user = newUser();
        UUID goalId = givenGoal(user);

        PushResponse response = push(user, new PushChange(GOAL, goalId, UPDATE, 0, Map.of("goal", goal(100))));
        flushAndClear();

        assertThat(goalRepository.findById(goalId).orElseThrow().getVersion()).isZero();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(GOAL, goalId, UPDATE, 0, Map.of()));
    }

    @Test
    @DisplayName("숫자는 값으로 비교해, DB 가 1.0E7 을 10000000 으로 돌려줘도 같은 목표면 버전을 올리지 않는다")
    void updateWithSameLargeDouble() {
        User user = newUser();
        UUID goalId = UUID.randomUUID();
        Map<String, Object> condition = new LinkedHashMap<>(condition(100));
        condition.put("value", 10000000.0);
        Map<String, Object> goal = goal(100);
        goal.put("conditions", List.of(condition));
        push(user, goalCreate(goalId, goal));
        flushAndClear();

        PushResponse response = push(user, new PushChange(GOAL, goalId, UPDATE, 0, Map.of("goal", goal)));
        flushAndClear();

        assertThat(goalRepository.findById(goalId).orElseThrow().getVersion()).isZero();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(GOAL, goalId, UPDATE, 0, Map.of()));
    }

    @Test
    @DisplayName("목표를 지운다")
    void deleteGoal() {
        User user = newUser();
        UUID goalId = givenGoal(user);

        PushResponse response = push(user, new PushChange(GOAL, goalId, DELETE, 0, null));
        flushAndClear();

        assertThat(goalRepository.findById(goalId)).isEmpty();
        assertThat(loggedChanges(response)).containsExactly(new SyncChange(GOAL, goalId, DELETE, 1, null));
    }

    @Test
    @DisplayName("조건이 없거나 20 개를 넘으면 요청을 거부한다")
    void rejectConditionCount() {
        User user = newUser();
        Map<String, Object> empty = goal(100);
        empty.put("conditions", List.of());
        Map<String, Object> tooMany = goal(100);
        tooMany.put("conditions", new ArrayList<>(Collections.nCopies(21, condition(100))));

        assertThatThrownBy(() -> push(user, goalCreate(UUID.randomUUID(), empty)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("conditions");
        assertThatThrownBy(() -> push(user, goalCreate(UUID.randomUUID(), tooMany)))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("conditions");
    }

    @Test
    @DisplayName("목표가 JSON 객체가 아니면 요청을 거부한다")
    void rejectGoalThatIsNotAnObject() {
        User user = newUser();

        assertThatThrownBy(() -> push(user, new PushChange(GOAL, UUID.randomUUID(), CREATE, null,
                Map.of("goal", List.of(condition(100))))))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("goal");
    }

    @Test
    @DisplayName("pull 은 목표를 앱이 쓴 그대로 돌려준다")
    void pullGoalState() {
        User user = newUser();
        UUID goalId = givenGoal(user);

        assertThat(syncService.pull(user.getId(), new PullRequest(UUID.randomUUID(), 0L)).resources())
                .containsExactly(PullResource.existing(GOAL, goalId, 0, new GoalState(goal(100))));
    }

    private UUID givenGoal(User user) {
        UUID goalId = UUID.randomUUID();
        push(user, goalCreate(goalId, goal(100)));
        flushAndClear();
        return goalId;
    }

    private static PushChange goalCreate(UUID goalId, Map<String, Object> goal) {
        return new PushChange(GOAL, goalId, CREATE, null, Map.of("goal", goal));
    }

    /** A goal as the app writes it, open since its start, with one bench press condition. */
    private static Map<String, Object> goal(int weight) {
        Map<String, Object> goal = new LinkedHashMap<>();
        goal.put("startedAt", "2026-12-01T00:00:00.000Z");
        goal.put("updatedAt", "2026-12-01T00:00:00.000Z");
        goal.put("endedAt", null);
        goal.put("direction", "Bench my body weight");
        goal.put("conditions", List.of(condition(weight)));
        return goal;
    }

    private static Map<String, Object> condition(int weight) {
        return Map.of(
                "id", "c1",
                "item", Map.of("kind", "exercise", "exerciseKey", "barbell_bench_press", "metric", "e1rm"),
                "comparison", "atLeast",
                "value", weight);
    }
}
