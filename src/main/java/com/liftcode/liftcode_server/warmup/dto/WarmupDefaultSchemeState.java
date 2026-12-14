package com.liftcode.liftcode_server.warmup.dto;

import java.util.List;

/** The stored fields of a user's default warmup scheme, returned as its pull state. */
public record WarmupDefaultSchemeState(List<WarmupStepState> steps) {}
