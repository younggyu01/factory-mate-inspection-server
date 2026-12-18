package com.hanium.smartglass.api.analyze;

import java.net.URI;

import com.hanium.smartglass.application.analyze.AnalyzeErrorCode;
import com.hanium.smartglass.application.analyze.AnalyzeException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class AnalyzeExceptionHandler {

    private static final URI ABOUT_BLANK = URI.create("about:blank");
    private static final URI ANALYZE_INSTANCE = URI.create("/api/v1/demo/experiments/analyze");

    @ExceptionHandler(AnalyzeException.class)
    public ResponseEntity<ProblemDetail> handleAnalyzeException(AnalyzeException exception) {
        ErrorPresentation presentation = presentationFor(exception.errorCode());
        ProblemDetail problemDetail = ProblemDetail.forStatusAndDetail(
                presentation.status(),
                presentation.detail());
        problemDetail.setType(ABOUT_BLANK);
        problemDetail.setTitle(presentation.title());
        problemDetail.setInstance(ANALYZE_INSTANCE);
        problemDetail.setProperty("errorCode", exception.errorCode().name());
        problemDetail.setProperty("correlationId", exception.correlationId());
        if (exception.upstreamStatus() != null) {
            problemDetail.setProperty("upstreamStatus", exception.upstreamStatus());
        }

        return ResponseEntity.status(presentation.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problemDetail);
    }

    private static ErrorPresentation presentationFor(AnalyzeErrorCode errorCode) {
        return switch (errorCode) {
            case INVALID_ANALYZE_REQUEST -> new ErrorPresentation(
                    HttpStatus.BAD_REQUEST,
                    "Invalid analyze request",
                    "The analyze request is invalid.");
            case ANALYZE_PROCESSING_ERROR -> new ErrorPresentation(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Analyze processing error",
                    "The analyze request could not be processed.");
            case LSTM_INPUT_REJECTED -> new ErrorPresentation(
                    HttpStatus.UNPROCESSABLE_CONTENT,
                    "LSTM input rejected",
                    "The experiment file was rejected by the analysis service.");
            case LSTM_UNAVAILABLE -> new ErrorPresentation(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "LSTM unavailable",
                    "The analysis service is currently unavailable.");
            case LSTM_UPSTREAM_ERROR -> new ErrorPresentation(
                    HttpStatus.BAD_GATEWAY,
                    "LSTM upstream error",
                    "The analysis service returned an unexpected error.");
            case LSTM_INVALID_RESPONSE -> new ErrorPresentation(
                    HttpStatus.BAD_GATEWAY,
                    "Invalid LSTM response",
                    "The analysis service returned an invalid response.");
        };
    }

    private record ErrorPresentation(HttpStatus status, String title, String detail) {
    }
}
