package com.liftcode.liftcode_server.warmup.service;

import com.liftcode.liftcode_server.exception.InvalidRequestException;
import com.liftcode.liftcode_server.warmup.domain.WarmupScheme;
import com.liftcode.liftcode_server.warmup.domain.WarmupStep;
import jakarta.annotation.Nullable;

import java.util.List;

/**
 * One pushed warmup step, in order. The percentage is boxed so that a missing one is caught, rather than read as 0.
 * Both warmup scheme types send their steps in this form.
 */
record WarmupStepValues(Double weightPercentage, @Nullable Integer reps) {

    WarmupStep toWarmupStep() {
        return new WarmupStep(weightPercentage, reps);
    }

    static List<WarmupStep> toWarmupSteps(List<WarmupStepValues> steps) {
        return steps.stream().map(WarmupStepValues::toWarmupStep).toList();
    }

    static List<WarmupStepValues> of(List<WarmupStep> steps) {
        return steps.stream().map(step -> new WarmupStepValues(step.weightPercentage(), step.reps())).toList();
    }

    /**
     * Applies the checks of the entity and the database before any write, so invalid steps return 400. A scheme has 1
     * to {@link WarmupScheme#MAX_STEPS} steps. Each step has a weight percentage of 0 to 100 and, optionally, 1 to 9,999 reps, as the app
     * checks ({@code warmup/validation.ts}).
     */
    static void requireValid(List<WarmupStepValues> steps) {
        if (steps.isEmpty()) {
            throw new InvalidRequestException("Field 'steps' must have at least one step");
        }
        if (steps.size() > WarmupScheme.MAX_STEPS) {
            throw new InvalidRequestException("Field 'steps' must have at most %d steps".formatted(WarmupScheme.MAX_STEPS));
        }
        for (WarmupStepValues step : steps) {
            if (step == null || step.weightPercentage() == null) {
                throw new InvalidRequestException("Missing or invalid value for field 'steps.weightPercentage'");
            }
            if (!(step.weightPercentage() >= 0 && step.weightPercentage() <= 100)) {
                throw new InvalidRequestException("Field 'steps.weightPercentage' must be 0 to 100");
            }
            if (step.reps() != null && (step.reps() < 1 || step.reps() > 9999)) {
                throw new InvalidRequestException("Field 'steps.reps' must be null or 1 to 9999");
            }
        }
    }
}
