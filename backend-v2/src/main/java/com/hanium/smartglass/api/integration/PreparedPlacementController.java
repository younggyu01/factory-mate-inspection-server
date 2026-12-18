package com.hanium.smartglass.api.integration;

import java.io.IOException;
import java.util.Collections;

import com.hanium.smartglass.application.integration.PreparedPlacementException;
import com.hanium.smartglass.application.integration.PreparedPlacementService;
import com.hanium.smartglass.application.simulation.model.PlacementValidationResult;
import com.hanium.smartglass.config.integration.IntegrationPlacementProperties;
import com.hanium.smartglass.config.integration.IntegrationPlacementProperties.ExecutionEvidence;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PreparedPlacementController {
    public static final String ENDPOINT = "/api/v1/integration/placement-validations";
    static final String CORRELATION_ATTRIBUTE = PreparedPlacementController.class.getName() + ".correlationId";
    private final PreparedPlacementService service;
    private final IntegrationPlacementProperties properties;

    public PreparedPlacementController(PreparedPlacementService service, IntegrationPlacementProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    // Content type is checked here so this controller's safe ProblemDetail also covers HTTP415.
    @PostMapping(path = ENDPOINT, produces = MediaType.APPLICATION_JSON_VALUE)
    public Envelope validate(HttpServletRequest request) {
        var types = Collections.list(request.getHeaders("Content-Type"));
        var encodings = Collections.list(request.getHeaders("Content-Encoding"));
        if (types.size() != 1 || !types.getFirst().matches(
                "(?i)[ \\t]*application/json[ \\t]*(?:;[ \\t]*charset[ \\t]*=[ \\t]*(?:UTF-8|\"UTF-8\")[ \\t]*)?")
                || (!encodings.isEmpty() && (encodings.size() != 1 || !encodings.getFirst().equalsIgnoreCase("identity")))) {
            throw new PreparedPlacementException(PreparedPlacementException.Code.UNSUPPORTED_PLACEMENT_MEDIA_TYPE, null, null);
        }
        if (request.getContentLengthLong() > PreparedPlacementRequest.MAX_BODY_BYTES) {
            throw PreparedPlacementException.invalid();
        }
        PreparedPlacementRequest input;
        try {
            input = PreparedPlacementRequest.decode(request.getInputStream().readNBytes(PreparedPlacementRequest.MAX_BODY_BYTES + 1));
        } catch (IOException exception) {
            throw PreparedPlacementException.invalid();
        }
        request.setAttribute(CORRELATION_ATTRIBUTE, input.correlationId());
        String principal = request.getUserPrincipal() == null ? null : request.getUserPrincipal().getName();
        return new Envelope("PREPARED", properties.executionEvidence(), service.validate(input.toCommand(principal)));
    }

    public record Envelope(String inputSource, ExecutionEvidence executionEvidence, PlacementValidationResult result) {}
}
