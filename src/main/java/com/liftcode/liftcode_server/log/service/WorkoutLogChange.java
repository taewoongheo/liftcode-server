package com.liftcode.liftcode_server.log.service;

import com.liftcode.liftcode_server.log.dto.WorkoutLogState;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;

/**
 * A pushed workout log change that {@link WorkoutLogSyncHandler#parse} has validated. A log is only created: it
 * never changes and is never deleted, so there is no update or delete.
 */
sealed interface WorkoutLogChange extends ParsedChange {

    record Creation(PushChange pushChange, WorkoutLogState parsedValues) implements WorkoutLogChange {}
}
