package com.liftcode.liftcode_server.setting.service;

import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * A pushed statistics setting change that {@link StatisticsSettingSyncHandler#parse} has validated, with its values
 * read into a typed record.
 */
sealed interface StatisticsSettingChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements StatisticsSettingChange {}

    record Update(PushChange pushChange, Values parsedValues) implements StatisticsSettingChange {}

    record Deletion(PushChange pushChange) implements StatisticsSettingChange {}

    /**
     * A create and an update send every field. The favorites keep the order the user chose them in. Null means the user
     * has not chosen any, and an empty list that the user removed every favorite.
     */
    record Values(@Nullable List<String> favorites) {}
}
