package com.liftcode.liftcode_server.common.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Runs the {@code @Scheduled} methods. Tests turn this off and call the methods themselves.
 */
@Configuration
@EnableScheduling
@ConditionalOnBooleanProperty(name = "liftcode.scheduling.enabled", matchIfMissing = true)
public class SchedulingConfig {}
