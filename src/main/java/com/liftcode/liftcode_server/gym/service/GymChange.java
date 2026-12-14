package com.liftcode.liftcode_server.gym.service;

import com.liftcode.liftcode_server.gym.domain.Gym;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;

import java.util.Collection;
import java.util.List;

/**
 * A pushed gym change that {@link GymSyncHandler#parse} has validated, with its values read into a typed record.
 */
sealed interface GymChange extends ParsedChange {

    record Creation(PushChange pushChange, Values parsedValues) implements GymChange {}

    record Update(PushChange pushChange, Values parsedValues) implements GymChange {}

    record Deletion(PushChange pushChange) implements GymChange {}

    /**
     * A create and an update send the same fields, since every field of a gym can change. The equipment weight
     * settings are separate resources. After parsing, the IDs are distinct and sorted, so the change log records
     * them in one order and an unchanged list compares equal to the stored one.
     */
    record Values(String name, List<String> equipmentIds, List<String> exerciseIds) {

        static Values of(Gym gym) {
            return new Values(gym.getName(), sorted(gym.getEquipmentIds()), sorted(gym.getExerciseIds()));
        }

        static List<String> sorted(Collection<String> ids) {
            return ids.stream().sorted().toList();
        }
    }
}
