package com.hanium.smartglass.application.simulation.model;

public enum SimulationFailureCode {
    INITIAL_STATE_COLLISION,
    TARGET_STATE_COLLISION,

    /** The semantic target is valid, but no valid IK or feasible goal configuration exists. */
    TARGET_UNREACHABLE,

    /** Target validity passed, but no collision-free trajectory satisfies planner constraints. */
    PLANNING_FAILED,

    EXECUTION_FAILED
}
