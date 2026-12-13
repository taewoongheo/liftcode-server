package com.liftcode.liftcode_server.goal.dto;

import java.util.Map;

/** The stored fields of a goal, returned as its pull state: the goal as the app wrote it. */
public record GoalState(Map<String, Object> goal) {}
