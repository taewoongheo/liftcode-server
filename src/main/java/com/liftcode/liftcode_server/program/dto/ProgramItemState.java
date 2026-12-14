package com.liftcode.liftcode_server.program.dto;

import java.util.UUID;

/** The stored fields of a program item, returned as its pull state. */
public record ProgramItemState(UUID programId, String sortKey) {}
