package com.liftcode.liftcode_server.workout.domain;

/**
 * Which neighbor an exercise forms a superset with. A superset is a pair of adjacent exercises, so an exercise has
 * at most one partner. Both exercises of a pair store their side, so linking or unlinking a pair changes both rows.
 * Two devices that link pairs sharing an exercise then change the same row, and the second gets a conflict on it.
 */
public enum SupersetPartner {
    NONE, PREVIOUS, NEXT
}
