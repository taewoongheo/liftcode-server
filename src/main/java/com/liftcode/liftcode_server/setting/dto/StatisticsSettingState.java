package com.liftcode.liftcode_server.setting.dto;

import jakarta.annotation.Nullable;

import java.util.List;

/**
 * The stored fields of a statistics setting, returned as its pull state. The favorites are in the order the user chose
 * them, and null when the user has not chosen any.
 */
public record StatisticsSettingState(@Nullable List<String> favorites) {}
