package com.liftcode.liftcode_server.warmup.dto;

import java.util.List;

/** The stored fields of a warmup scheme for one exercise, returned as its pull state. */
public record WarmupSchemeState(String exerciseKey, List<WarmupStepState> steps) {}
