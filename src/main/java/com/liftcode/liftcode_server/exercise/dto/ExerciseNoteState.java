package com.liftcode.liftcode_server.exercise.dto;

import jakarta.annotation.Nullable;

/** The stored fields of an exercise note, returned as its pull state. A cleared note is null. */
public record ExerciseNoteState(String exerciseKey, @Nullable String note) {}
