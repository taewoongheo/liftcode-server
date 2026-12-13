package com.liftcode.liftcode_server.gym.dto;

import java.util.List;

/**
 * The stored fields of a gym, returned as its pull state. The IDs are sorted.
 * A gym's equipment weight settings are separate resources.
 */
public record GymState(String name, List<String> equipmentIds, List<String> exerciseIds) {}
