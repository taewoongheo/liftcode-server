package com.liftcode.liftcode_server.body.dto;

import com.liftcode.liftcode_server.body.domain.MeasurementSetting.DistanceUnit;

/** The stored fields of a measurement setting, returned as its pull state. */
public record MeasurementSettingState(DistanceUnit distanceUnit) {}
