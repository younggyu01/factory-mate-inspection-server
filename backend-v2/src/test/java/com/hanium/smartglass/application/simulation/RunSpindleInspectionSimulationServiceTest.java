package com.hanium.smartglass.application.simulation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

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
import com.hanium.smartglass.application.simulation.model.SimulationRobotType;
import com.hanium.smartglass.application.simulation.model.SimulationScenarioType;
import com.hanium.smartglass.application.simulation.model.SimulationSceneVersion;
import com.hanium.smartglass.application.simulation.port.out.SimulationPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class RunSpindleInspectionSimulationServiceTest {

    private SimulationPort simulationPort;
    private RunSpindleInspectionSimulationService service;

    @BeforeEach
    void setUp() {
        simulationPort = mock(SimulationPort.class);
        service = new RunSpindleInspectionSimulationService(simulationPort);
        when(simulationPort.simulate(any(SimulationRequest.class)))
                .thenAnswer(invocation -> successfulResult(invocation.getArgument(0)));
    }

    @Test
    void mapsPreparedNominalObservationToFixedSimulationRequestAndCallsPortOnce() {
        UUID sourceInferenceId = UUID.randomUUID();
        RunSpindleInspectionSimulationCommand command =
                new RunSpindleInspectionSimulationCommand(
                        sourceInferenceId,
                        observation(SceneCondition.NOMINAL));

        SimulationResult result = service.run(command);

        ArgumentCaptor<SimulationRequest> requestCaptor =
                ArgumentCaptor.forClass(SimulationRequest.class);
        verify(simulationPort).simulate(requestCaptor.capture());
        verifyNoMoreInteractions(simulationPort);

        SimulationRequest request = requestCaptor.getValue();
        assertThat(request.simulationRunId()).isNotNull();
        assertThat(result.simulationRunId()).isEqualTo(request.simulationRunId());
        assertThat(request.correlationId()).isEqualTo("correlation-prepared");
        assertThat(request.equipmentId()).isEqualTo("CNC-MILL-01");
        assertThat(request.scenarioType())
                .isEqualTo(SimulationScenarioType.CNC_SPINDLE_INSPECTION);
        assertThat(request.sceneVersion()).isEqualTo(SimulationSceneVersion.CNC_CELL_V1);
        assertThat(request.robotType()).isEqualTo(SimulationRobotType.UR10E);
        assertThat(request.inspectionTarget()).isEqualTo(InspectionTarget.SPINDLE_AREA);
        assertThat(request.sceneCondition()).isEqualTo(SceneCondition.NOMINAL);
        assertThat(command.sourceInferenceId()).isEqualTo(sourceInferenceId);
    }

    @Test
    void mapsPreparedKnownObstacleObservationWithoutPredictingPlannerOutcome() {
        service.run(new RunSpindleInspectionSimulationCommand(
                UUID.randomUUID(),
                observation(SceneCondition.KNOWN_OBSTACLE_PRESENT)));

        ArgumentCaptor<SimulationRequest> requestCaptor =
                ArgumentCaptor.forClass(SimulationRequest.class);
        verify(simulationPort).simulate(requestCaptor.capture());

        assertThat(requestCaptor.getValue().sceneCondition())
                .isEqualTo(SceneCondition.KNOWN_OBSTACLE_PRESENT);
    }

    @Test
    void allowsPreparedStandaloneCommandWithoutSourceInferenceId() {
        RunSpindleInspectionSimulationCommand command =
                new RunSpindleInspectionSimulationCommand(
                        null,
                        observation(SceneCondition.NOMINAL));

        SimulationResult result = service.run(command);

        assertThat(command.sourceInferenceId()).isNull();
        assertThat(result).isNotNull();
        verify(simulationPort).simulate(any(SimulationRequest.class));
    }

    @Test
    void requiresExplicitInspectIntentBeforeCallingPort() {
        PhysicalObservation observation = mock(PhysicalObservation.class);
        when(observation.intent()).thenReturn(null);

        assertThatThrownBy(() -> service.run(
                new RunSpindleInspectionSimulationCommand(null, observation)))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("intent must be INSPECT");

        verifyNoInteractions(simulationPort);
    }

    @Test
    void requiresSpindleAreaTargetBeforeCallingPort() {
        PhysicalObservation observation = mock(PhysicalObservation.class);
        when(observation.intent()).thenReturn(InspectionIntent.INSPECT);
        when(observation.inspectionTarget()).thenReturn(null);

        assertThatThrownBy(() -> service.run(
                new RunSpindleInspectionSimulationCommand(null, observation)))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("inspectionTarget must be SPINDLE_AREA");

        verifyNoInteractions(simulationPort);
    }

    @Test
    void robotControlRequestExcludesBusinessAssociationAndObservationMetadata() {
        assertThat(Arrays.stream(SimulationRequest.class.getRecordComponents())
                .map(RecordComponent::getName)
                .toList())
                .containsExactly(
                        "simulationRunId",
                        "correlationId",
                        "equipmentId",
                        "scenarioType",
                        "sceneVersion",
                        "robotType",
                        "inspectionTarget",
                        "sceneCondition")
                .doesNotContain("sourceInferenceId", "workerQuestion", "capturedAt");
    }

    @Test
    void rejectsNullCommandBeforeCallingPort() {
        assertThatThrownBy(() -> service.run(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("command must not be null");

        verifyNoInteractions(simulationPort);
    }

    private static PhysicalObservation observation(SceneCondition sceneCondition) {
        return new PhysicalObservation(
                "correlation-prepared",
                "CNC-MILL-01",
                PhysicalObservationSourceType.PREPARED,
                InspectionIntent.INSPECT,
                InspectionTarget.SPINDLE_AREA,
                sceneCondition,
                "Inspect the spindle area",
                Instant.parse("2026-08-21T01:02:03Z"));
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
