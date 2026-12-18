package com.hanium.smartglass.application.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.stream.Stream;

import com.hanium.smartglass.application.simulation.model.InspectionIntent;
import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.PhysicalObservation;
import com.hanium.smartglass.application.simulation.model.PhysicalObservationSourceType;
import com.hanium.smartglass.application.simulation.model.RunSpindleInspectionSimulationCommand;
import com.hanium.smartglass.application.simulation.model.SceneCondition;
import com.hanium.smartglass.application.simulation.model.SimulationExecutionStatus;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.model.SimulationResult;
import com.hanium.smartglass.application.simulation.model.SimulationResultStatus;
import com.hanium.smartglass.application.simulation.port.out.SimulationPort;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortException;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortFailure;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

class SpindleInspectionSimulationApplicationServiceTest {

    private static final String CORRELATION_ID = "rv101-correlation-42";

    private ObjectProvider<SimulationPort> simulationPortProvider;
    private SimulationPort simulationPort;
    private SpindleInspectionSimulationApplicationService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        simulationPortProvider = mock(ObjectProvider.class);
        simulationPort = mock(SimulationPort.class);
        when(simulationPortProvider.getIfAvailable()).thenReturn(simulationPort);
        service = new SpindleInspectionSimulationApplicationService(simulationPortProvider);
    }

    @Test
    void enabledModeDelegatesThroughExistingCoreServiceAndPort() {
        when(simulationPort.simulate(any(SimulationRequest.class)))
                .thenAnswer(invocation -> successfulResult(invocation.getArgument(0)));

        SimulationResult result = service.run(command());

        ArgumentCaptor<SimulationRequest> requestCaptor =
                ArgumentCaptor.forClass(SimulationRequest.class);
        verify(simulationPort).simulate(requestCaptor.capture());
        SimulationRequest request = requestCaptor.getValue();
        assertThat(result.simulationRunId()).isEqualTo(request.simulationRunId());
        assertThat(request.correlationId()).isEqualTo(CORRELATION_ID);
        assertThat(request.equipmentId()).isEqualTo("CNC-MILL-01");
        assertThat(request.scenarioType().name()).isEqualTo("CNC_SPINDLE_INSPECTION");
        assertThat(request.sceneVersion().name()).isEqualTo("CNC_CELL_V1");
        assertThat(request.robotType().name()).isEqualTo("UR10E");
        assertThat(request.inspectionTarget()).isEqualTo(InspectionTarget.SPINDLE_AREA);
        assertThat(request.sceneCondition()).isEqualTo(SceneCondition.NOMINAL);
    }

    @Test
    void disabledModeMapsMissingPortToUnavailable() {
        when(simulationPortProvider.getIfAvailable()).thenReturn(null);

        assertApplicationError(
                service,
                SimulationErrorCode.SIMULATION_UNAVAILABLE,
                null);
    }

    @Test
    void connectivityFailureMapsToUnavailable() {
        when(simulationPort.simulate(any(SimulationRequest.class)))
                .thenThrow(new SimulationPortException(
                        SimulationPortFailure.UNAVAILABLE,
                        new IllegalStateException("internal URL")));

        assertApplicationError(
                service,
                SimulationErrorCode.SIMULATION_UNAVAILABLE,
                null);
    }

    @Test
    void timeoutFailureMapsToTimeout() {
        when(simulationPort.simulate(any(SimulationRequest.class)))
                .thenThrow(new SimulationPortException(
                        SimulationPortFailure.TIMEOUT,
                        new IllegalStateException("internal timeout")));

        assertApplicationError(
                service,
                SimulationErrorCode.SIMULATION_TIMEOUT,
                null);
    }

    @ParameterizedTest(name = "upstream HTTP {0} maps to {1}")
    @MethodSource("httpFailureMappings")
    void upstreamHttpFailureUsesApprovedMapping(
            int upstreamStatus,
            SimulationPortFailure portFailure,
            SimulationErrorCode expectedErrorCode
    ) {
        when(simulationPort.simulate(any(SimulationRequest.class)))
                .thenThrow(new SimulationPortException(portFailure, upstreamStatus));

        assertApplicationError(service, expectedErrorCode, upstreamStatus);
    }

    @Test
    void invalidAdapterResponseMapsToInvalidResponse() {
        when(simulationPort.simulate(any(SimulationRequest.class)))
                .thenThrow(new SimulationPortException(
                        SimulationPortFailure.INVALID_RESPONSE,
                        new IllegalStateException("raw adapter body and internal class")));

        assertApplicationError(
                service,
                SimulationErrorCode.SIMULATION_INVALID_RESPONSE,
                null);
    }

    @Test
    void unexpectedFailureMapsToProcessingError() {
        when(simulationPort.simulate(any(SimulationRequest.class)))
                .thenThrow(new IllegalStateException("private scene path and secret"));

        assertApplicationError(
                service,
                SimulationErrorCode.SIMULATION_PROCESSING_ERROR,
                null);
    }

    private static Stream<Arguments> httpFailureMappings() {
        return Stream.of(
                Arguments.of(
                        503,
                        SimulationPortFailure.UNAVAILABLE,
                        SimulationErrorCode.SIMULATION_UNAVAILABLE),
                Arguments.of(
                        504,
                        SimulationPortFailure.TIMEOUT,
                        SimulationErrorCode.SIMULATION_TIMEOUT),
                Arguments.of(
                        401,
                        SimulationPortFailure.UPSTREAM_ERROR,
                        SimulationErrorCode.SIMULATION_UPSTREAM_ERROR),
                Arguments.of(
                        429,
                        SimulationPortFailure.UPSTREAM_ERROR,
                        SimulationErrorCode.SIMULATION_UPSTREAM_ERROR),
                Arguments.of(
                        500,
                        SimulationPortFailure.UPSTREAM_ERROR,
                        SimulationErrorCode.SIMULATION_UPSTREAM_ERROR));
    }

    private static void assertApplicationError(
            SpindleInspectionSimulationApplicationService service,
            SimulationErrorCode expectedErrorCode,
            Integer expectedUpstreamStatus
    ) {
        SimulationApplicationException exception = catchThrowableOfType(
                SimulationApplicationException.class,
                () -> service.run(command()));

        assertThat(exception).isNotNull();
        assertThat(exception.errorCode()).isEqualTo(expectedErrorCode);
        assertThat(exception.correlationId()).isEqualTo(CORRELATION_ID);
        assertThat(exception.upstreamStatus()).isEqualTo(expectedUpstreamStatus);
    }

    private static RunSpindleInspectionSimulationCommand command() {
        PhysicalObservation observation = new PhysicalObservation(
                CORRELATION_ID,
                "CNC-MILL-01",
                PhysicalObservationSourceType.ROKID_RV101,
                InspectionIntent.INSPECT,
                InspectionTarget.SPINDLE_AREA,
                SceneCondition.NOMINAL,
                "Inspect the spindle area",
                Instant.parse("2026-09-05T08:30:00Z"));
        return new RunSpindleInspectionSimulationCommand(null, observation);
    }

    private static SimulationResult successfulResult(SimulationRequest request) {
        return new SimulationResult(
                request.simulationRunId(),
                request.correlationId(),
                request.scenarioType(),
                request.sceneVersion(),
                request.robotType(),
                request.inspectionTarget(),
                SimulationResultStatus.COMPLETED,
                true,
                true,
                true,
                SimulationExecutionStatus.COMPLETED,
                true,
                1.25,
                null);
    }
}
