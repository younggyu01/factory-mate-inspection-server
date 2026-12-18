package com.hanium.smartglass.application.simulation.port.out;

import com.hanium.smartglass.application.simulation.model.PlacementValidationResult;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;

/** Outbound placement validation; intent and PhysicalObservation belong to the caller. */
public interface PlacementValidationPort {
    PlacementValidationResult validate(SimulationRequest request);
}
