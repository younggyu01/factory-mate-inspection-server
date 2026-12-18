package com.hanium.smartglass.api.integration;

import java.net.URI;

import com.hanium.smartglass.application.integration.PreparedPlacementException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = PreparedPlacementController.class)
public class PreparedPlacementExceptionHandler {
    @ExceptionHandler(PreparedPlacementException.class)
    public ResponseEntity<ProblemDetail> failure(PreparedPlacementException exception) {
        HttpStatus status = switch (exception.code()) {
            case INVALID_PLACEMENT_REQUEST -> HttpStatus.BAD_REQUEST;
            case UNSUPPORTED_PLACEMENT_MEDIA_TYPE -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
            case PLACEMENT_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case PLACEMENT_TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
            case PLACEMENT_UPSTREAM_ERROR, PLACEMENT_INVALID_RESPONSE -> HttpStatus.BAD_GATEWAY;
            case PLACEMENT_PROCESSING_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        String detail = switch (exception.code()) {
            case INVALID_PLACEMENT_REQUEST -> "The prepared placement request is invalid.";
            case UNSUPPORTED_PLACEMENT_MEDIA_TYPE -> "The request must use uncompressed UTF-8 application/json.";
            case PLACEMENT_UNAVAILABLE -> "The placement service is currently unavailable.";
            case PLACEMENT_TIMEOUT -> "The placement service timed out. Execution cancellation is not established.";
            case PLACEMENT_UPSTREAM_ERROR -> "The placement service returned an unexpected error.";
            case PLACEMENT_INVALID_RESPONSE -> "The placement service returned an invalid response.";
            case PLACEMENT_PROCESSING_ERROR -> "The prepared placement request could not be processed.";
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setTitle(status.getReasonPhrase());
        problem.setInstance(URI.create(PreparedPlacementController.ENDPOINT));
        problem.setProperty("errorCode", exception.code().name());
        if (exception.correlationId() != null) { problem.setProperty("correlationId", exception.correlationId()); }
        if (exception.upstreamStatus() != null) { problem.setProperty("upstreamStatus", exception.upstreamStatus()); }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ProblemDetail> unexpected(HttpServletRequest request) {
        Object correlation = request.getAttribute(PreparedPlacementController.CORRELATION_ATTRIBUTE);
        return failure(new PreparedPlacementException(PreparedPlacementException.Code.PLACEMENT_PROCESSING_ERROR,
                correlation instanceof String value ? value : null, null));
    }
}
