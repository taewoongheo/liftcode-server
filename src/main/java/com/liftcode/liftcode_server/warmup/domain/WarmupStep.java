package com.liftcode.liftcode_server.warmup.domain;

import jakarta.persistence.CheckConstraint;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.util.List;

@Embeddable
public record WarmupStep(
        @Column(nullable = false, check = @CheckConstraint(constraint = "weight_percentage between 0 and 100"))
        double weightPercentage,
        @Column(check = @CheckConstraint(constraint = "reps between 1 and 9999"))
        Integer reps) {

    public WarmupStep {
        if (!Double.isFinite(weightPercentage) || weightPercentage < 0 || weightPercentage > 100) {
            throw new IllegalArgumentException("Weight percentage must be between 0 and 100");
        }
        if (reps != null && (reps < 1 || reps > 9999)) {
            throw new IllegalArgumentException("Reps must be between 1 and 9999");
        }
    }

    /**
     * Replaces a scheme's steps with at least one step. Steps equal to the stored ones leave the collection untouched,
     * so that Hibernate does not mark the scheme dirty.
     */
    static void replace(List<WarmupStep> stored, List<WarmupStep> steps) {
        var replacement = List.copyOf(steps);
        if (replacement.isEmpty()) {
            throw new IllegalArgumentException("A warmup scheme requires at least one step");
        }
        if (stored.equals(replacement)) {
            return;
        }
        stored.clear();
        stored.addAll(replacement);
    }
}
