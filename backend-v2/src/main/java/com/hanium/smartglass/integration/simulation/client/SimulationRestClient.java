package com.hanium.smartglass.integration.simulation.client;

import java.net.ConnectException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.util.Objects;
import java.util.UUID;

import com.hanium.smartglass.application.simulation.model.InspectionTarget;
import com.hanium.smartglass.application.simulation.model.SimulationExecutionStatus;
import com.hanium.smartglass.application.simulation.model.SimulationFailureCode;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.model.SimulationResult;
import com.hanium.smartglass.application.simulation.model.SimulationResultStatus;
import com.hanium.smartglass.application.simulation.model.SimulationRobotType;
import com.hanium.smartglass.application.simulation.model.SimulationScenarioType;
import com.hanium.smartglass.application.simulation.model.SimulationSceneVersion;
import com.hanium.smartglass.application.simulation.port.out.SimulationPort;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortException;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortFailure;
import com.hanium.smartglass.integration.simulation.dto.SimulationRequestDto;
import com.hanium.smartglass.integration.simulation.dto.SimulationResponseDto;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

public final class SimulationRestClient implements SimulationPort {

    private static final String SIMULATION_RUNS_PATH = "/internal/v1/simulation-runs";

    private final RestClient restClient;
    private final String serviceToken;

    public SimulationRestClient(RestClient restClient, String serviceToken) {
        this.restClient = Objects.requireNonNull(restClient, "restClient must not be null");
        if (!StringUtils.hasText(serviceToken)) {
            throw new IllegalArgumentException("serviceToken must not be blank");
        }
        this.serviceToken = serviceToken;
    }

    @Override
    public SimulationResult simulate(SimulationRequest request) {
        SimulationRequestDto requestDto = SimulationRequestDto.from(request);
        SimulationResponseDto response;

        try {
            response = restClient.post()
                    .uri(SIMULATION_RUNS_PATH)
                    .contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(serviceToken))
                    .body(requestDto)
                    .retrieve()
                    .onStatus(
                            status -> !status.is2xxSuccessful(),
                            (requestDetails, responseDetails) -> {
                                throw httpFailure(
                                        responseDetails.getStatusCode().value());
                            })
                    .body(SimulationResponseDto.class);
        } catch (RestClientResponseException exception) {
            throw httpFailure(exception.getStatusCode().value());
        } catch (ResourceAccessException exception) {
            throw classifyTransportException(exception);
        } catch (RestClientException | HttpMessageConversionException exception) {
            throw new SimulationPortException(
                    SimulationPortFailure.INVALID_RESPONSE,
                    exception);
        }

        validateRequiredWireSemantics(response);
        validateIdentity(request, response);
        return toDomain(response);
    }

    static SimulationPortException classifyTransportException(
            ResourceAccessException exception
    ) {
        if (hasCause(exception, HttpConnectTimeoutException.class)) {
            return new SimulationPortException(
                    SimulationPortFailure.UNAVAILABLE,
                    exception);
        }
        if (hasCause(exception, HttpTimeoutException.class)) {
            return new SimulationPortException(
                    SimulationPortFailure.TIMEOUT,
                    exception);
        }
        if (hasCause(exception, ConnectException.class)) {
            return new SimulationPortException(
                    SimulationPortFailure.UNAVAILABLE,
                    exception);
        }
        return new SimulationPortException(
                SimulationPortFailure.UNAVAILABLE,
                exception);
    }

    private static boolean hasCause(Throwable throwable, Class<? extends Throwable> causeType) {
        Throwable current = throwable;
        while (current != null) {
            if (causeType.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static void validateRequiredWireSemantics(SimulationResponseDto response) {
        if (response == null) {
            throw invalidResponse("response body is empty");
        }

        requireText(response.simulationRunId(), "simulationRunId");
        requireText(response.correlationId(), "correlationId");
        requireText(response.scenarioType(), "scenarioType");
        requireText(response.sceneVersion(), "sceneVersion");
        requireText(response.robotType(), "robotType");
        requireText(response.inspectionTarget(), "inspectionTarget");
        requireText(response.status(), "status");
        requirePresent(response.initialStateCollisionFree(), "initialStateCollisionFree");
        requirePresent(response.planningSucceeded(), "planningSucceeded");
        requireText(response.executionStatus(), "executionStatus");
        requirePresent(response.targetReached(), "targetReached");

        if (response.failureCode() != null && response.failureCode().isBlank()) {
            throw invalidResponse("failureCode must be absent or a nonblank value");
        }
        if (response.trajectoryDurationSeconds() != null
                && (!Double.isFinite(response.trajectoryDurationSeconds())
                || response.trajectoryDurationSeconds() <= 0.0)) {
            throw invalidResponse("trajectoryDurationSeconds must be positive and finite when present");
        }
    }

    private static void validateIdentity(SimulationRequest request, SimulationResponseDto response) {
        requireIdentityMatch(request.simulationRunId().toString(), response.simulationRunId(), "simulationRunId");
        requireIdentityMatch(request.correlationId(), response.correlationId(), "correlationId");
        requireIdentityMatch(request.scenarioType().name(), response.scenarioType(), "scenarioType");
        requireIdentityMatch(request.sceneVersion().name(), response.sceneVersion(), "sceneVersion");
        requireIdentityMatch(request.robotType().name(), response.robotType(), "robotType");
        requireIdentityMatch(request.inspectionTarget().name(), response.inspectionTarget(), "inspectionTarget");
    }

    private static SimulationResult toDomain(SimulationResponseDto response) {
        try {
            SimulationFailureCode failureCode = response.failureCode() == null
                    ? null
                    : SimulationFailureCode.valueOf(response.failureCode());

            return new SimulationResult(
                    UUID.fromString(response.simulationRunId()),
                    response.correlationId(),
                    SimulationScenarioType.valueOf(response.scenarioType()),
                    SimulationSceneVersion.valueOf(response.sceneVersion()),
                    SimulationRobotType.valueOf(response.robotType()),
                    InspectionTarget.valueOf(response.inspectionTarget()),
                    SimulationResultStatus.valueOf(response.status()),
                    response.initialStateCollisionFree(),
                    response.targetStateCollisionFree(),
                    response.planningSucceeded(),
                    SimulationExecutionStatus.valueOf(response.executionStatus()),
                    response.targetReached(),
                    response.trajectoryDurationSeconds(),
                    failureCode);
        } catch (IllegalArgumentException exception) {
            throw new SimulationPortException(
                    SimulationPortFailure.INVALID_RESPONSE,
                    exception);
        }
    }

    private static void requireText(String value, String fieldName) {
        if (!StringUtils.hasText(value)) {
            throw invalidResponse(fieldName + " is missing or blank");
        }
    }

    private static void requirePresent(Boolean value, String fieldName) {
        if (value == null) {
            throw invalidResponse(fieldName + " is missing");
        }
    }

    private static void requireIdentityMatch(String expected, String actual, String fieldName) {
        if (!expected.equals(actual)) {
            throw invalidResponse(fieldName + " identity does not match request");
        }
    }

    private static SimulationPortException invalidResponse(String detail) {
        return new SimulationPortException(
                SimulationPortFailure.INVALID_RESPONSE,
                new IllegalArgumentException(detail));
    }

    private static SimulationPortException httpFailure(int upstreamStatus) {
        SimulationPortFailure failure = switch (upstreamStatus) {
            case 503 -> SimulationPortFailure.UNAVAILABLE;
            case 504 -> SimulationPortFailure.TIMEOUT;
            default -> SimulationPortFailure.UPSTREAM_ERROR;
        };
        return new SimulationPortException(failure, upstreamStatus);
    }
}
