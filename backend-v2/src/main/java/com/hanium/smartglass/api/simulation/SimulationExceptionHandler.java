package com.hanium.smartglass.api.simulation;

import java.net.URI;

import com.hanium.smartglass.api.simulation.dto.SmartGlassSpindleInspectionSimulationRequest;
import com.hanium.smartglass.application.simulation.SimulationApplicationException;
import com.hanium.smartglass.application.simulation.SimulationErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = SmartGlassSpindleInspectionSimulationController.class)
public class SimulationExceptionHandler {

    private static final URI ABOUT_BLANK = URI.create("about:blank");
    private static final URI ENDPOINT =
            URI.create(SmartGlassSpindleInspectionSimulationController.ENDPOINT);

    @ExceptionHandler(SimulationApplicationException.class)
    public ResponseEntity<ProblemDetail> handleSimulationApplicationException(
            SimulationApplicationException exception
    ) {
        return response(
                exception.errorCode(),
                exception.correlationId(),
                exception.upstreamStatus());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleValidationFailure(
            MethodArgumentNotValidException exception
    ) {
        String correlationId = null;
        Object target = exception.getBindingResult().getTarget();
        if (target instanceof SmartGlassSpindleInspectionSimulationRequest request
                && StringUtils.hasText(request.correlationId())) {
            correlationId = request.correlationId();
        }
        return response(SimulationErrorCode.INVALID_SIMULATION_REQUEST, correlationId, null);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> handleUnreadableRequest() {
        return response(SimulationErrorCode.INVALID_SIMULATION_REQUEST, null, null);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ProblemDetail> handleUnexpectedRuntimeException(
            HttpServletRequest request
    ) {
        Object correlationId = request.getAttribute(
                SmartGlassSpindleInspectionSimulationController.CORRELATION_ID_ATTRIBUTE);
        String safeCorrelationId = correlationId instanceof String value
                && StringUtils.hasText(value) ? value : null;
        return response(SimulationErrorCode.SIMULATION_PROCESSING_ERROR, safeCorrelationId, null);
    }

    private static ResponseEntity<ProblemDetail> response(
            SimulationErrorCode errorCode,
            String correlationId,
            Integer upstreamStatus
    ) {
        ErrorPresentation presentation = presentationFor(errorCode);
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(
                presentation.status(),
                presentation.detail());
        problemDetail.setType(ABOUT_BLANK);
        problemDetail.setTitle(presentation.title());
        problemDetail.setInstance(ENDPOINT);
        problemDetail.setProperty("errorCode", errorCode.name());
        if (StringUtils.hasText(correlationId)) {
            problemDetail.setProperty("correlationId", correlationId);
        }
        if (upstreamStatus != null) {
            problemDetail.setProperty("upstreamStatus", upstreamStatus);
        }

        return ResponseEntity.status(presentation.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problemDetail);
    }

    private static ErrorPresentation presentationFor(SimulationErrorCode errorCode) {
        return switch (errorCode) {
            case INVALID_SIMULATION_REQUEST -> new ErrorPresentation(
                    HttpStatus.BAD_REQUEST,
                    "Invalid simulation request",
                    "The simulation request is invalid.");
            case SIMULATION_UPSTREAM_ERROR -> new ErrorPresentation(
                    HttpStatus.BAD_GATEWAY,
                    "Simulation upstream error",
                    "The simulation service returned an unexpected error.");
            case SIMULATION_INVALID_RESPONSE -> new ErrorPresentation(
                    HttpStatus.BAD_GATEWAY,
                    "Invalid simulation response",
                    "The simulation service returned an invalid response.");
            case SIMULATION_UNAVAILABLE -> new ErrorPresentation(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Simulation unavailable",
                    "The simulation service is currently unavailable.");
            case SIMULATION_TIMEOUT -> new ErrorPresentation(
                    HttpStatus.GATEWAY_TIMEOUT,
                    "Simulation timeout",
                    "The simulation service timed out.");
            case SIMULATION_PROCESSING_ERROR -> new ErrorPresentation(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Simulation processing error",
                    "The simulation request could not be processed.");
        };
    }

    private record ErrorPresentation(HttpStatus status, String title, String detail) {
    }
}
