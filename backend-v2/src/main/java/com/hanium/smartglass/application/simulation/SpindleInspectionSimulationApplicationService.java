package com.hanium.smartglass.application.simulation;

import com.hanium.smartglass.application.simulation.model.RunSpindleInspectionSimulationCommand;
import com.hanium.smartglass.application.simulation.model.SimulationResult;
import com.hanium.smartglass.application.simulation.port.in.RunSpindleInspectionSimulationUseCase;
import com.hanium.smartglass.application.simulation.port.out.SimulationPort;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public final class SpindleInspectionSimulationApplicationService
        implements RunSpindleInspectionSimulationUseCase {

    private final ObjectProvider<SimulationPort> simulationPortProvider;

    public SpindleInspectionSimulationApplicationService(
            ObjectProvider<SimulationPort> simulationPortProvider
    ) {
        this.simulationPortProvider = simulationPortProvider;
    }

    @Override
    public SimulationResult run(RunSpindleInspectionSimulationCommand command) {
        String correlationId = correlationIdOf(command);
        SimulationPort simulationPort = simulationPortProvider.getIfAvailable();
        if (simulationPort == null) {
            throw new SimulationApplicationException(
                    SimulationErrorCode.SIMULATION_UNAVAILABLE,
                    correlationId,
                    null);
        }

        try {
            return new RunSpindleInspectionSimulationService(simulationPort).run(command);
        } catch (SimulationPortException exception) {
            throw mapPortException(exception, correlationId);
        } catch (RuntimeException exception) {
            throw applicationException(
                    SimulationErrorCode.SIMULATION_PROCESSING_ERROR,
                    correlationId,
                    exception);
        }
    }

    private static SimulationApplicationException mapPortException(
            SimulationPortException exception,
            String correlationId
    ) {
        SimulationErrorCode errorCode = switch (exception.failure()) {
            case UNAVAILABLE -> SimulationErrorCode.SIMULATION_UNAVAILABLE;
            case TIMEOUT -> SimulationErrorCode.SIMULATION_TIMEOUT;
            case UPSTREAM_ERROR -> SimulationErrorCode.SIMULATION_UPSTREAM_ERROR;
            case INVALID_RESPONSE -> SimulationErrorCode.SIMULATION_INVALID_RESPONSE;
        };
        return new SimulationApplicationException(
                errorCode,
                correlationId,
                exception.upstreamStatus(),
                exception);
    }

    private static SimulationApplicationException applicationException(
            SimulationErrorCode errorCode,
            String correlationId,
            RuntimeException cause
    ) {
        return new SimulationApplicationException(errorCode, correlationId, cause);
    }

    private static String correlationIdOf(RunSpindleInspectionSimulationCommand command) {
        if (command == null || command.observation() == null) {
            return null;
        }
        return command.observation().correlationId();
    }
}
