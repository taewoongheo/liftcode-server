package com.liftcode.liftcode_server.gym.service;

import com.liftcode.liftcode_server.common.domain.WeightUnit;
import com.liftcode.liftcode_server.gym.domain.GymEquipmentWeightSetting;
import com.liftcode.liftcode_server.gym.domain.WeightMethod;
import com.liftcode.liftcode_server.gym.domain.WeightRange;
import com.liftcode.liftcode_server.sync.dto.push.PushChange;
import com.liftcode.liftcode_server.sync.service.ParsedChange;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * A pushed equipment weight setting change that {@link GymEquipmentWeightSettingSyncHandler#parse} has validated,
 * with its values read into a typed record. Resetting a setting to the app's default is a delete.
 */
sealed interface GymEquipmentWeightSettingChange extends ParsedChange {

    record Creation(PushChange pushChange, CreationValues parsedValues) implements GymEquipmentWeightSettingChange {}

    /** The gym and the equipment identify the setting, so they are sent only on a create. */
    record CreationValues(
            UUID gymId,
            String equipmentId,
            WeightMethod activeWeightMethod,
            WeightUnit rangeUnit,
            WeightUnit barUnit,
            @Nullable Double barWeight,
            List<Range> ranges,
            List<Double> plateDenominations) {

        CreationValues(UUID gymId, String equipmentId, UpdateValues values) {
            this(gymId, equipmentId, values.activeWeightMethod(), values.rangeUnit(), values.barUnit(),
                    values.barWeight(), values.ranges(), values.plateDenominations());
        }

        UpdateValues settingValues() {
            return new UpdateValues(activeWeightMethod, rangeUnit, barUnit, barWeight, ranges, plateDenominations);
        }
    }

    record Update(PushChange pushChange, UpdateValues parsedValues) implements GymEquipmentWeightSettingChange {}

    /**
     * Every field of a setting but its gym and equipment. Both weight methods keep their values, so switching the
     * active method keeps the other one's ranges or bar and plates. After parsing, ranges are sorted by position and
     * plate weights in ascending order, so the change log records them in one order.
     */
    record UpdateValues(
            WeightMethod activeWeightMethod,
            WeightUnit rangeUnit,
            WeightUnit barUnit,
            @Nullable Double barWeight,
            List<Range> ranges,
            List<Double> plateDenominations) {

        static UpdateValues of(GymEquipmentWeightSetting setting) {
            List<Range> ranges = setting.getRanges().entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .map(entry -> new Range(entry.getKey(), entry.getValue().minWeight(),
                            entry.getValue().maxWeight(), entry.getValue().increment()))
                    .toList();
            return new UpdateValues(setting.getActiveWeightMethod(), setting.getRangeUnit(), setting.getBarUnit(),
                    setting.getBarWeight(), ranges, setting.getPlateDenominations().stream().sorted().toList());
        }

        /** Called after {@link WeightSettingRules#checkValues}, which makes every position an integer. */
        Map<Integer, WeightRange> rangesByPosition() {
            Map<Integer, WeightRange> byPosition = new TreeMap<>();
            ranges.forEach(range -> byPosition.put(range.position().intValue(),
                    new WeightRange(range.minWeight(), range.maxWeight(), range.increment())));
            return byPosition;
        }
    }

    /**
     * A range of selectable weights at its stored position. The fields are boxed so that a missing one is caught,
     * rather than read as 0.
     * The position is a {@link Number} so that a fraction stays a {@code Double} and is rejected, rather than truncated
     * to an {@code Integer} by the mapper.
     */
    record Range(Number position, Double minWeight, Double maxWeight, Double increment) {}

    record Deletion(PushChange pushChange) implements GymEquipmentWeightSettingChange {}
}
