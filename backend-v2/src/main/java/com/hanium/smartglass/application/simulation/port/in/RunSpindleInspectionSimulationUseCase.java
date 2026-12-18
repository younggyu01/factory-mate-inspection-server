package com.hanium.smartglass.application.simulation.port.in;

import com.hanium.smartglass.application.simulation.model.RunSpindleInspectionSimulationCommand;
import com.hanium.smartglass.application.simulation.model.SimulationResult;

public interface RunSpindleInspectionSimulationUseCase {

    SimulationResult run(RunSpindleInspectionSimulationCommand command);
}
