package com.liftcode.liftcode_server.warmup.dto;

import com.liftcode.liftcode_server.warmup.domain.WarmupStep;
import jakarta.annotation.Nullable;

import java.util.List;

/** One stored warmup step, in a scheme's pull state. */
public record WarmupStepState(double weightPercentage, @Nullable Integer reps) {

    public static List<WarmupStepState> of(List<WarmupStep> steps) {
        return steps.stream().map(step -> new WarmupStepState(step.weightPercentage(), step.reps())).toList();
    }
}
