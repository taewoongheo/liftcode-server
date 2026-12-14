package com.liftcode.liftcode_server.goal.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;

import java.util.Map;

/** A pushed goal change that {@link GoalSyncHandler#parse} has validated, with its values read into a typed record. */
sealed interface GoalChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements GoalChange {}

    record Update(PushChange pushChange, Values parsedValues) implements GoalChange {}

    record Deletion(PushChange pushChange) implements GoalChange {}

    /**
     * A create and an update send the whole goal. The server stores it as the app wrote it, as one JSON object, and
     * checks only what the database checks: a list of 1 to 20 conditions.
     */
    record Values(Map<String, Object> goal) {}
}
