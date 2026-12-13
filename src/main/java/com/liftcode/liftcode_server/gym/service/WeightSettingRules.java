package com.liftcode.liftcode_server.gym.service;

import com.liftcode.liftcode_server.common.domain.WeightUnit;
import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.gym.domain.WeightMethod;
import com.liftcode.liftcode_server.gym.service.GymEquipmentWeightSettingChange.Range;
import com.liftcode.liftcode_server.gym.service.GymEquipmentWeightSettingChange.UpdateValues;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.liftcode.liftcode_server.gym.domain.WeightMethod.BAR_AND_PLATES;
import static com.liftcode.liftcode_server.gym.domain.WeightMethod.RANGE;

/**
 * Checks one equipment weight setting as the app's weight editor does ({@code gym/weight-settings/validation.ts}),
 * so a setting the app would refuse to save is rejected with 400. Weights are compared in kilograms, whatever unit
 * the setting stores them in, as the app does.
 * <ul>
 *   <li>The equipment supports weight settings, and every method that has values, including the active one.</li>
 *   <li>The active method has values: at least one range, or a bar weight with at least one plate.</li>
 *   <li>A bar weight and plates come together. A setting may keep the inactive method's values.</li>
 *   <li>Each weight is 0 to 500 kg. A range has max at least min and an increment of at least 0.5 lb, and all ranges
 *       together offer at most 5,000 weights. A plate weighs at least 0.1 kg, and plates are distinct.</li>
 * </ul>
 */
final class WeightSettingRules {

    static final double KILOGRAMS_PER_POUND = 0.45359237;
    static final double MAX_WEIGHT_KG = 500;
    static final double MIN_STORED_INTERVAL_KG = 0.5 * KILOGRAMS_PER_POUND;
    static final double MIN_PLATE_KG = 0.1;
    static final int MAX_WEIGHT_OPTIONS = 5_000;
    static final double WEIGHT_TOLERANCE = 0.000001;

    private WeightSettingRules() {
    }

    /**
     * Checks the values on their own and returns them with ranges sorted by position and plates in ascending order.
     * Whether the equipment supports the methods is checked by {@link #checkMethods}.
     */
    static UpdateValues checkValues(UpdateValues values) {
        List<Range> ranges = checkRanges(values.ranges(), values.rangeUnit());
        List<Double> plates = checkPlates(values.plateDenominations(), values.barUnit());
        Double barWeight = values.barWeight();
        if (barWeight != null && !isAllowedWeight(kilograms(barWeight, values.barUnit()))) {
            throw new InvalidRequestException("Field 'barWeight' must be 0 to %s kg".formatted(MAX_WEIGHT_KG));
        }
        if ((barWeight == null) != plates.isEmpty()) {
            throw new InvalidRequestException("A bar weight and at least one plate must be sent together");
        }
        boolean hasActiveValues = values.activeWeightMethod() == RANGE ? !ranges.isEmpty() : barWeight != null;
        if (!hasActiveValues) {
            throw new InvalidRequestException(
                    "The active weight method has no values: " + values.activeWeightMethod());
        }
        return new UpdateValues(values.activeWeightMethod(), values.rangeUnit(), values.barUnit(), barWeight,
                ranges, plates);
    }

    /** Checks that the equipment supports the active method and every method that has values. */
    static void checkMethods(String equipmentId, Set<WeightMethod> supported, UpdateValues values) {
        if (supported.isEmpty()) {
            throw new InvalidRequestException("Equipment has no weight settings: " + equipmentId);
        }
        Set<WeightMethod> used = new HashSet<>(Set.of(values.activeWeightMethod()));
        if (!values.ranges().isEmpty()) {
            used.add(RANGE);
        }
        if (values.barWeight() != null) {
            used.add(BAR_AND_PLATES);
        }
        for (WeightMethod method : used) {
            if (!supported.contains(method)) {
                throw new InvalidRequestException("Equipment %s does not support %s".formatted(equipmentId, method));
            }
        }
    }

    private static List<Range> checkRanges(List<Range> ranges, WeightUnit unit) {
        Set<Integer> positions = new HashSet<>();
        long options = 0;
        for (Range range : ranges) {
            if (range == null || range.position() == null || range.minWeight() == null || range.maxWeight() == null
                    || range.increment() == null) {
                throw new InvalidRequestException("Missing or invalid value for field 'ranges'");
            }
            if (!(range.position() instanceof Integer position) || position < 0 || !positions.add(position)) {
                throw new InvalidRequestException(
                        "Field 'ranges' must have distinct integer positions of 0 or more: " + range.position());
            }
            double min = kilograms(range.minWeight(), unit);
            double max = kilograms(range.maxWeight(), unit);
            double increment = kilograms(range.increment(), unit);
            if (!isAllowedWeight(min) || !isAllowedWeight(max) || !isAllowedWeight(increment) || max < min
                    || increment + WEIGHT_TOLERANCE < MIN_STORED_INTERVAL_KG) {
                throw new InvalidRequestException("Field 'ranges' has an invalid range at position " + range.position());
            }
            options += (long) Math.floor((range.maxWeight() - range.minWeight()) / range.increment()) + 1;
        }
        if (options > MAX_WEIGHT_OPTIONS) {
            throw new InvalidRequestException("Field 'ranges' offers more than %d weights".formatted(MAX_WEIGHT_OPTIONS));
        }
        return ranges.stream().sorted(Comparator.comparingInt(range -> range.position().intValue())).toList();
    }

    private static List<Double> checkPlates(List<Double> plates, WeightUnit unit) {
        Set<Double> seen = new HashSet<>();
        for (Double plate : plates) {
            if (plate == null || !isAllowedWeight(kilograms(plate, unit)) || kilograms(plate, unit) < MIN_PLATE_KG) {
                throw new InvalidRequestException(
                        "Field 'plateDenominations' must have weights of %s to %s kg".formatted(MIN_PLATE_KG, MAX_WEIGHT_KG));
            }
            if (!seen.add(plate)) {
                throw new InvalidRequestException("Duplicate value in field 'plateDenominations': " + plate);
            }
        }
        return plates.stream().sorted().toList();
    }

    private static double kilograms(double weight, WeightUnit unit) {
        return unit == WeightUnit.LB ? weight * KILOGRAMS_PER_POUND : weight;
    }

    private static boolean isAllowedWeight(double kilograms) {
        return Double.isFinite(kilograms) && kilograms >= 0 && kilograms <= MAX_WEIGHT_KG + WEIGHT_TOLERANCE;
    }
}
