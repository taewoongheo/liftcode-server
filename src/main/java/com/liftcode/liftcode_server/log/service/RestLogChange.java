package com.liftcode.liftcode_server.log.service;

import com.liftcode.liftcode_server.log.dto.RestLogState;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;

/**
 * A pushed rest log change that {@link RestLogSyncHandler#parse} has validated. As with a workout log, there is no
 * update or delete.
 */
sealed interface RestLogChange extends ParsedChange {

    record Creation(PushChange pushChange, RestLogState parsedValues) implements RestLogChange {}
}
