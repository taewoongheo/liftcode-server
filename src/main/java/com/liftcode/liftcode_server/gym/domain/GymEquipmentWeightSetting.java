package com.liftcode.liftcode_server.gym.domain;

import com.liftcode.liftcode_server.common.domain.VersionedEntity;
import com.liftcode.liftcode_server.common.domain.WeightUnit;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.BatchSize;
import org.hibernate.annotations.ColumnDefault;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.util.*;

@Entity
@Table(name = "gym_equipment_weight_settings", uniqueConstraints = @UniqueConstraint(
        columnNames = {"gym_id", "equipment_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GymEquipmentWeightSetting extends VersionedEntity {

    private static final WeightUnit DEFAULT_UNIT = WeightUnit.LB;

    public GymEquipmentWeightSetting(
            @NonNull UUID id,
            @NonNull Gym gym,
            @NonNull String equipmentId,
            @NonNull WeightMethod activeWeightMethod) {
        this.id = id;
        this.gym = gym;
        this.equipmentId = equipmentId;
        this.activeWeightMethod = activeWeightMethod;
    }

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "gym_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Gym gym;

    @Column(name = "equipment_id", nullable = false,
            check = @CheckConstraint(constraint = "length(trim(equipment_id)) > 0"))
    private String equipmentId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private WeightMethod activeWeightMethod;

    @Enumerated(EnumType.STRING)
    @ColumnDefault("'LB'")
    @Column(nullable = false)
    private WeightUnit rangeUnit = DEFAULT_UNIT;

    @Enumerated(EnumType.STRING)
    @ColumnDefault("'LB'")
    @Column(nullable = false)
    private WeightUnit barUnit = DEFAULT_UNIT;

    @Column(check = @CheckConstraint(constraint = "bar_weight >= 0 and bar_weight < 'Infinity'"))
    private Double barWeight;

    public void changeBarWeight(Double barWeight) {
        this.barWeight = barWeight;
    }

    public void changeWeightMethod(@NonNull WeightMethod method) {
        this.activeWeightMethod = method;
    }

    public void changeRangeUnit(@NonNull WeightUnit unit) {
        this.rangeUnit = unit;
    }

    public void changeBarUnit(@NonNull WeightUnit unit) {
        this.barUnit = unit;
    }

    /**
     * Replaces the ranges by position. Only the positions that are gone are removed and only the ranges that differ
     * are put, so Hibernate writes only those rows and an unchanged map leaves the setting's version as it was.
     * A put of an equal range would still mark the map dirty.
     */
    public void replaceRanges(@NonNull Map<Integer, WeightRange> next) {
        List<Integer> removed = ranges.keySet().stream()
                .filter(position -> !next.containsKey(position))
                .toList();
        removed.forEach(ranges::remove);
        next.forEach((position, range) -> {
            if (!range.equals(ranges.get(position))) {
                ranges.put(position, range);
            }
        });
    }

    /** Replaces the plate weights, changing the set in place as {@link #replaceRanges} does. */
    public void replacePlateDenominations(@NonNull Collection<Double> next) {
        plateDenominations.retainAll(next);
        plateDenominations.addAll(next);
    }

    @ElementCollection
    @BatchSize(size = 100)
    @CollectionTable(name = "gym_equipment_weight_ranges", joinColumns = @JoinColumn(name = "gym_equipment_weight_setting_id"),
            indexes = @Index(name = "gym_equipment_weight_ranges_setting_id_idx", columnList = "gym_equipment_weight_setting_id"))
    @MapKeyColumn(name = "position", columnDefinition = "integer check (position >= 0)")
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Map<Integer, WeightRange> ranges = new TreeMap<>();

    @ElementCollection
    @BatchSize(size = 100)
    @CollectionTable(name = "gym_plate_denominations", joinColumns = @JoinColumn(name = "gym_equipment_weight_setting_id"),
            indexes = @Index(name = "gym_plate_denominations_setting_id_idx", columnList = "gym_equipment_weight_setting_id"))
    @Column(name = "weight", nullable = false,
            check = @CheckConstraint(constraint = "weight > 0 and weight < 'Infinity'"))
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Set<Double> plateDenominations = new HashSet<>();
}
