package com.liftcode.liftcode_server.gym.dto;

import jakarta.annotation.Nullable;

import java.util.UUID;

/** The stored fields of a gym selection, returned as its pull state. The gym is null when none is selected. */
public record GymSelectionState(@Nullable UUID gymId) {}
