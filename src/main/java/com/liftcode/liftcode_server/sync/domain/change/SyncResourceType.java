package com.liftcode.liftcode_server.sync.domain.change;

/**
 * The resource types that sync handles. The declaration order is the order in which an operation's changes
 * are applied, so a type must be declared after every type it references: {@code PROGRAM_ITEM} after
 * {@code PROGRAM}, {@code WORKOUT} after {@code PROGRAM_ITEM}, {@code WORKOUT_SET} after {@code WORKOUT_EXERCISE}. Reordering the constants changes
 * which operations can be applied.
 */
public enum SyncResourceType {
    USER,
    USER_BODY_PROFILE,
    BODY_MEASUREMENT,
    MEASUREMENT_SETTING,
    GOAL,
    GYM,
    GYM_EQUIPMENT_WEIGHT_SETTING,
    WORKOUT_SETTING,
    STATISTICS_SETTING,
    REST_TIMER_CATEGORY_OVERRIDE,
    REST_TIMER_EXERCISE_OVERRIDE,
    WARMUP_DEFAULT_SCHEME,
    WARMUP_SCHEME,
    EXERCISE_NOTE,
    PROGRAM,
    PROGRAM_ITEM,
    WORKOUT,
    WORKOUT_EXERCISE,
    WORKOUT_SET,
    TRAINING_LOG,
    EXERCISE_LOG,
    SET_LOG
}
