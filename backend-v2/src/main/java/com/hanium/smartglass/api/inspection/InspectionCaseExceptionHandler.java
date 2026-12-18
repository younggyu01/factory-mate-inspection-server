package com.hanium.smartglass.api.inspection;

import java.net.URI;

import com.hanium.smartglass.application.inspection.InspectionCaseException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = InspectionCaseController.class)
public class InspectionCaseExceptionHandler {

    @ExceptionHandler(InspectionCaseException.class)
    public ResponseEntity<ProblemDetail> failure(InspectionCaseException exception) {
        HttpStatus status = switch (exception.code()) {
            case INVALID_INSPECTION_CASE_REQUEST, INVALID_IDEMPOTENCY_KEY, INVALID_CASE_ID -> HttpStatus.BAD_REQUEST;
            case UNSUPPORTED_INSPECTION_CASE_MEDIA_TYPE -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
            case INSPECTION_CASE_NOT_FOUND -> HttpStatus.NOT_FOUND;
            case IDEMPOTENCY_KEY_CONFLICT -> HttpStatus.CONFLICT;
            case INSPECTION_CASE_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case INSPECTION_CASE_PERSISTENCE_ERROR, INSPECTION_CASE_PROCESSING_ERROR -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        String detail = switch (exception.code()) {
            case INVALID_INSPECTION_CASE_REQUEST -> "The inspection case request is invalid.";
            case UNSUPPORTED_INSPECTION_CASE_MEDIA_TYPE -> "The request must use uncompressed UTF-8 application/json.";
            case INVALID_IDEMPOTENCY_KEY ->
                    "Exactly one Idempotency-Key header of 16-128 characters [A-Za-z0-9._:-] is required.";
            case INVALID_CASE_ID -> "The caseId must be a lowercase canonical UUID.";
            case INSPECTION_CASE_NOT_FOUND -> "The inspection case was not found.";
            case IDEMPOTENCY_KEY_CONFLICT -> "The Idempotency-Key was already used with a different request.";
            case INSPECTION_CASE_UNAVAILABLE -> "Inspection case persistence is not enabled on this server.";
            case INSPECTION_CASE_PERSISTENCE_ERROR -> "The inspection case could not be stored or read.";
            case INSPECTION_CASE_PROCESSING_ERROR -> "The inspection case request could not be processed.";
        };
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("about:blank"));
        problem.setTitle(status.getReasonPhrase());
        problem.setInstance(URI.create(InspectionCaseController.ENDPOINT));
        problem.setProperty("errorCode", exception.code().name());
        if (exception.correlationId() != null) { problem.setProperty("correlationId", exception.correlationId()); }
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ProblemDetail> unexpected(HttpServletRequest request) {
        Object correlation = request.getAttribute(InspectionCaseController.CORRELATION_ATTRIBUTE);
        return failure(new InspectionCaseException(InspectionCaseException.Code.INSPECTION_CASE_PROCESSING_ERROR,
                correlation instanceof String value ? value : null));
    }
}
