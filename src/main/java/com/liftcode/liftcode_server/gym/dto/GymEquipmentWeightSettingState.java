package com.liftcode.liftcode_server.gym.dto;

import com.liftcode.liftcode_server.common.domain.WeightUnit;
import com.liftcode.liftcode_server.gym.domain.WeightMethod;
import jakarta.annotation.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * The stored fields of an equipment weight setting, returned as its pull state. Ranges are sorted by position and
 * plate weights in ascending order.
 */
public record GymEquipmentWeightSettingState(
        UUID gymId,
        String equipmentId,
        WeightMethod activeWeightMethod,
        WeightUnit rangeUnit,
        WeightUnit barUnit,
        @Nullable Double barWeight,
        List<Range> ranges,
        List<Double> plateDenominations) {

    /** A range of selectable weights at its stored position. Positions may have gaps. */
    public record Range(int position, double minWeight, double maxWeight, double increment) {}
}
