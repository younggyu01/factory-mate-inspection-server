package com.hanium.smartglass.api.simulation;

import com.hanium.smartglass.api.simulation.dto.SmartGlassSpindleInspectionSimulationRequest;
import com.hanium.smartglass.api.simulation.dto.SmartGlassSpindleInspectionSimulationResponse;
import com.hanium.smartglass.application.simulation.model.RunSpindleInspectionSimulationCommand;
import com.hanium.smartglass.application.simulation.model.SimulationResult;
import com.hanium.smartglass.application.simulation.port.in.RunSpindleInspectionSimulationUseCase;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/smart-glass")
public class SmartGlassSpindleInspectionSimulationController {

    static final String ENDPOINT = "/api/v1/smart-glass/spindle-inspection-simulations";
    static final String CORRELATION_ID_ATTRIBUTE =
            SmartGlassSpindleInspectionSimulationController.class.getName() + ".correlationId";

    private final RunSpindleInspectionSimulationUseCase simulationUseCase;

    public SmartGlassSpindleInspectionSimulationController(
            RunSpindleInspectionSimulationUseCase simulationUseCase
    ) {
        this.simulationUseCase = simulationUseCase;
    }

    @PostMapping(
            path = "/spindle-inspection-simulations",
            consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public SmartGlassSpindleInspectionSimulationResponse run(
            @Valid @RequestBody SmartGlassSpindleInspectionSimulationRequest request,
            HttpServletRequest servletRequest
    ) {
        servletRequest.setAttribute(CORRELATION_ID_ATTRIBUTE, request.correlationId());
        RunSpindleInspectionSimulationCommand command =
                new RunSpindleInspectionSimulationCommand(
                        null,
                        request.toPhysicalObservation());
        SimulationResult result = simulationUseCase.run(command);
        return SmartGlassSpindleInspectionSimulationResponse.from(result);
    }
}
