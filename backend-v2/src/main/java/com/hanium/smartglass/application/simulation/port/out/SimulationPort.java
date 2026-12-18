package com.hanium.smartglass.application.simulation.port.out;

import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.model.SimulationResult;

public interface SimulationPort {

    SimulationResult simulate(SimulationRequest request);
}
