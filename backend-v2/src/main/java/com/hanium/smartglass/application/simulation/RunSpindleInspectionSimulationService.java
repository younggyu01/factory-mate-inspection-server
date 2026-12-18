package com.hanium.smartglass.application.simulation;

import java.util.Objects;
import java.util.UUID;

import com.hanium.smartglass.application.simulation.model.InspectionIntent;
import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.PhysicalObservation;
import com.hanium.smartglass.application.simulation.model.RunSpindleInspectionSimulationCommand;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.model.SimulationResult;
import com.hanium.smartglass.application.simulation.model.SimulationRobotType;
import com.hanium.smartglass.application.simulation.model.SimulationScenarioType;
import com.hanium.smartglass.application.simulation.model.SimulationSceneVersion;
import com.hanium.smartglass.application.simulation.port.out.SimulationPort;

public final class RunSpindleInspectionSimulationService {

    private final SimulationPort simulationPort;

    public RunSpindleInspectionSimulationService(SimulationPort simulationPort) {
        this.simulationPort = Objects.requireNonNull(
                simulationPort,
                "simulationPort must not be null");
    }

    public SimulationResult run(RunSpindleInspectionSimulationCommand command) {
        Objects.requireNonNull(command, "command must not be null");
        PhysicalObservation observation = Objects.requireNonNull(
                command.observation(),
                "observation must not be null");
        if (observation.intent() != InspectionIntent.INSPECT) {
            throw new IllegalArgumentException("intent must be INSPECT");
        }
        if (observation.inspectionTarget() != InspectionTarget.SPINDLE_AREA) {
            throw new IllegalArgumentException(
                    "inspectionTarget must be SPINDLE_AREA");
        }

        SimulationRequest request = new SimulationRequest(
                UUID.randomUUID(),
                observation.correlationId(),
                observation.equipmentId(),
                SimulationScenarioType.CNC_SPINDLE_INSPECTION,
                SimulationSceneVersion.CNC_CELL_V1,
                SimulationRobotType.UR10E,
                InspectionTarget.SPINDLE_AREA,
                observation.sceneCondition());

        return simulationPort.simulate(request);
    }
}
