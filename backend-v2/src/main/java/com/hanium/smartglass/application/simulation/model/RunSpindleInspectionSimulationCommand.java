package com.hanium.smartglass.application.simulation.model;

import java.util.Objects;
import java.util.UUID;

public record RunSpindleInspectionSimulationCommand(
        UUID sourceInferenceId,
        PhysicalObservation observation
) {

    public RunSpindleInspectionSimulationCommand {
        Objects.requireNonNull(observation, "observation must not be null");
    }
}
