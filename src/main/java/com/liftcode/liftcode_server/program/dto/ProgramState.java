package com.liftcode.liftcode_server.program.dto;

import java.time.Instant;

/** The stored fields of a program, returned as its pull state. */
public record ProgramState(String name, Instant progressStartedAt) {}
