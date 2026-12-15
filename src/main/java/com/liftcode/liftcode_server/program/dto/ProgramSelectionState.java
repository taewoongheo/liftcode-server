package com.liftcode.liftcode_server.program.dto;

import jakarta.annotation.Nullable;

import java.util.UUID;

/** The stored fields of a program selection, returned as its pull state. The program is null when none is selected. */
public record ProgramSelectionState(@Nullable UUID programId) {}
