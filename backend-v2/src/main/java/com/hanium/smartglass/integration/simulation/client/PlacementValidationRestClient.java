package com.hanium.smartglass.integration.simulation.client;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import com.hanium.smartglass.application.simulation.model.PlacementValidationResult;
import com.hanium.smartglass.application.simulation.model.SimulationRequest;
import com.hanium.smartglass.application.simulation.port.out.PlacementValidationPort;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortException;
import com.hanium.smartglass.application.simulation.port.out.SimulationPortFailure;
import com.hanium.smartglass.integration.simulation.client.PlacementValidationResponseValidator.RequestContext;
import com.hanium.smartglass.integration.simulation.dto.PlacementValidationResponseDto;
import com.hanium.smartglass.integration.simulation.dto.SimulationRequestDto;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/** Explicitly constructed transport. Use the owning factory for real HTTP calls. */
public final class PlacementValidationRestClient implements PlacementValidationPort, AutoCloseable {
    private static final String PATH = "/internal/v2/state-validations";
    private static final int LIMIT = PlacementValidationResponseDto.MAX_BODY_BYTES;
    private final RestClient restClient;
    private final String serviceToken;
    private final long readTimeoutNanos;
    private final Runnable closeTransport;
    private final AtomicBoolean closed = new AtomicBoolean();

    /** Caller owns the supplied RestClient resources (also used by mock HTTP tests). */
    public PlacementValidationRestClient(RestClient restClient, String serviceToken, Duration readTimeout) {
        this(restClient, serviceToken, readTimeout, () -> {});
    }

    /** Factory transfers transport ownership via an idempotently invoked close action. */
    public PlacementValidationRestClient(RestClient restClient, String serviceToken,
            Duration readTimeout, Runnable closeTransport) {
        this.restClient = Objects.requireNonNull(restClient);
        if (serviceToken == null || serviceToken.isBlank()
                || serviceToken.indexOf('\r') >= 0 || serviceToken.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("Invalid placement service token configuration");
        }
        if (readTimeout == null || readTimeout.compareTo(Duration.ofMillis(1)) < 0) {
            throw new IllegalArgumentException("Invalid placement read timeout configuration");
        }
        this.readTimeoutNanos = readTimeout.toNanos();
        this.serviceToken = serviceToken;
        this.closeTransport = Objects.requireNonNull(closeTransport);
    }

    @Override
    public PlacementValidationResult validate(SimulationRequest request) {
        // Outside the upstream error boundary: direct-call profile errors are local input errors.
        RequestContext context = context(request);
        if (closed.get()) {
            throw new IllegalStateException("Placement transport is closed");
        }
        long started = System.nanoTime();
        checkInterrupted();
        try {
            return restClient.post().uri(PATH)
                    .accept(MediaType.APPLICATION_JSON).contentType(MediaType.APPLICATION_JSON)
                    .headers(headers -> {
                        headers.setBearerAuth(serviceToken);
                        headers.set(HttpHeaders.ACCEPT_ENCODING, "identity");
                    })
                    .body(SimulationRequestDto.from(request))
                    .exchange((sent, response) -> {
                        // Spring 7.0.8 response.close() drains. Close only the underlying stream.
                        // exchange(..., false) makes this callback the sole response resource owner.
                        try (InputStream body = response.getBody()) {
                            int status = response.getStatusCode().value();
                            if (status != 200) {
                                throw statusFailure(status);
                            }
                            validateHeaders(response.getHeaders());
                            byte[] bytes = boundedRead(body, started);
                            return PlacementValidationResponseValidator.decodeAndValidate(context, bytes);
                        } catch (IOException exception) {
                            throw new UncheckedIOException(exception);
                        }
                    }, false);
        } catch (SimulationPortException exception) {
            // Also discard any suppressed stream-close exception attached by try-with-resources.
            throw new SimulationPortException(exception.failure(), exception.upstreamStatus());
        } catch (RuntimeException exception) {
            throw transportFailure(exception, started);
        }
    }

    private static RequestContext context(SimulationRequest request) {
        try {
            if (request == null) {
                throw new IllegalArgumentException();
            }
            var context = new RequestContext(request.simulationRunId().toString(),
                    request.correlationId(), request.equipmentId(), request.scenarioType().name(),
                    request.sceneVersion().name(), request.robotType().name(),
                    request.inspectionTarget().name(), request.sceneCondition().name());
            if (!context.scenarioType().equals("CNC_SPINDLE_INSPECTION")
                    || !context.sceneVersion().equals("CNC_CELL_V1")
                    || !context.robotType().equals("UR10E")
                    || !context.inspectionTarget().equals("SPINDLE_AREA")) {
                throw new IllegalArgumentException();
            }
            return context;
        } catch (IllegalArgumentException exception) {
            throw new IllegalArgumentException("Invalid placement request profile");
        }
    }

    private static void validateHeaders(HttpHeaders headers) {
        var types = headers.get(HttpHeaders.CONTENT_TYPE);
        // Restrict parameters too: duplicate charset and combined media types are ambiguous.
        if (types == null || types.size() != 1 || !types.getFirst().matches(
                "(?i)[ \\t]*application/json[ \\t]*(?:;[ \\t]*charset[ \\t]*=[ \\t]*(?:UTF-8|\"UTF-8\")[ \\t]*)?")) {
            throw failure(SimulationPortFailure.INVALID_RESPONSE);
        }
        var encodings = headers.get(HttpHeaders.CONTENT_ENCODING);
        if (encodings != null && (encodings.size() != 1
                || !encodings.getFirst().trim().equalsIgnoreCase("identity"))) {
            throw failure(SimulationPortFailure.INVALID_RESPONSE);
        }
        var lengths = headers.get(HttpHeaders.CONTENT_LENGTH);
        if (lengths != null) {
            if (lengths.size() != 1 || !lengths.getFirst().matches("[0-9]+")
                    || headers.containsHeader(HttpHeaders.TRANSFER_ENCODING)) {
                throw failure(SimulationPortFailure.INVALID_RESPONSE);
            }
            try {
                if (Long.parseLong(lengths.getFirst()) > LIMIT) {
                    throw failure(SimulationPortFailure.INVALID_RESPONSE);
                }
            } catch (NumberFormatException exception) {
                throw failure(SimulationPortFailure.INVALID_RESPONSE);
            }
        }
    }

    private byte[] boundedRead(InputStream body, long started) throws IOException {
        byte[] bytes = new byte[LIMIT + 1];
        int count = 0;
        while (count < bytes.length) {
            checkInterrupted();
            checkDeadline(started);
            int read = body.read(bytes, count, bytes.length - count);
            checkDeadline(started);
            if (read == -1) {
                break;
            }
            count += read;
        }
        if (count > LIMIT) {
            throw failure(SimulationPortFailure.INVALID_RESPONSE);
        }
        return Arrays.copyOf(bytes, count);
    }

    private void checkDeadline(long started) {
        if (expired(started)) {
            throw failure(SimulationPortFailure.TIMEOUT);
        }
    }

    private boolean expired(long started) {
        return System.nanoTime() - started >= readTimeoutNanos;
    }

    private static void checkInterrupted() {
        if (Thread.currentThread().isInterrupted()) {
            throw failure(SimulationPortFailure.UNAVAILABLE);
        }
    }

    private SimulationPortException transportFailure(RuntimeException exception, long started) {
        boolean connect = false;
        boolean timeout = false;
        boolean io = false;
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable cause = exception; cause != null && visited.add(cause); cause = cause.getCause()) {
            connect |= cause instanceof HttpConnectTimeoutException || cause instanceof ConnectException;
            timeout |= cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException;
            io |= cause instanceof IOException;
            if (cause instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        }
        // Never retain the raw exception: HTTP headers, payload or parser details may be in it.
        if (Thread.currentThread().isInterrupted()) {
            return failure(SimulationPortFailure.UNAVAILABLE);
        }
        if (connect) {
            return failure(SimulationPortFailure.UNAVAILABLE);
        }
        // JDK factory's body deadline closes the stream with IOException, without a timeout cause.
        if (timeout || (io && expired(started))) {
            return failure(SimulationPortFailure.TIMEOUT);
        }
        return failure(exception instanceof ResourceAccessException
                ? SimulationPortFailure.UNAVAILABLE : SimulationPortFailure.INVALID_RESPONSE);
    }

    private static SimulationPortException statusFailure(int status) {
        SimulationPortFailure failure = switch (status) {
            case 503 -> SimulationPortFailure.UNAVAILABLE;
            case 504 -> SimulationPortFailure.TIMEOUT;
            default -> status >= 200 && status < 300
                    ? SimulationPortFailure.INVALID_RESPONSE : SimulationPortFailure.UPSTREAM_ERROR;
        };
        return new SimulationPortException(failure, status);
    }

    private static SimulationPortException failure(SimulationPortFailure failure) {
        return new SimulationPortException(failure, (Integer) null);
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            closeTransport.run();
        }
    }
}
