package com.hanium.smartglass.api.inspection;

import java.io.IOException;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

import com.hanium.smartglass.application.inspection.InspectionCaseCreation;
import com.hanium.smartglass.application.inspection.InspectionCaseException;
import com.hanium.smartglass.application.inspection.InspectionCaseException.Code;
import com.hanium.smartglass.application.inspection.InspectionCaseService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InspectionCaseController {
    public static final String ENDPOINT = "/api/v1/inspection-cases";
    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String REPLAYED_HEADER = "Idempotent-Replayed";
    static final String CORRELATION_ATTRIBUTE = InspectionCaseController.class.getName() + ".correlationId";
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9._:-]{16,128}");
    private static final Pattern CASE_ID = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern JSON_CONTENT_TYPE = Pattern.compile(
            "(?i)[ \\t]*application/json[ \\t]*(?:;[ \\t]*charset[ \\t]*=[ \\t]*(?:UTF-8|\"UTF-8\")[ \\t]*)?");

    private final InspectionCaseService service;

    public InspectionCaseController(InspectionCaseService service) {
        this.service = service;
    }

    @PostMapping(path = ENDPOINT, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<InspectionCaseResponse> create(HttpServletRequest request) {
        List<String> types = Collections.list(request.getHeaders("Content-Type"));
        List<String> encodings = Collections.list(request.getHeaders("Content-Encoding"));
        if (types.size() != 1 || !JSON_CONTENT_TYPE.matcher(types.getFirst()).matches()
                || (!encodings.isEmpty() && (encodings.size() != 1 || !encodings.getFirst().equalsIgnoreCase("identity")))) {
            throw new InspectionCaseException(Code.UNSUPPORTED_INSPECTION_CASE_MEDIA_TYPE, null);
        }
        List<String> keys = Collections.list(request.getHeaders(IDEMPOTENCY_KEY_HEADER));
        if (keys.size() != 1 || !IDEMPOTENCY_KEY.matcher(keys.getFirst()).matches()) {
            throw new InspectionCaseException(Code.INVALID_IDEMPOTENCY_KEY, null);
        }
        if (request.getContentLengthLong() > CreateInspectionCaseRequest.MAX_BODY_BYTES) {
            throw new InspectionCaseException(Code.INVALID_INSPECTION_CASE_REQUEST, null);
        }
        CreateInspectionCaseRequest input;
        try {
            input = CreateInspectionCaseRequest.decode(
                    request.getInputStream().readNBytes(CreateInspectionCaseRequest.MAX_BODY_BYTES + 1));
        } catch (IOException exception) {
            throw new InspectionCaseException(Code.INVALID_INSPECTION_CASE_REQUEST, null);
        }
        request.setAttribute(CORRELATION_ATTRIBUTE, input.correlationId());
        InspectionCaseCreation creation = service.create(input.toCommand(principal(request), keys.getFirst()));
        InspectionCaseResponse body = InspectionCaseResponse.from(creation.inspectionCase());
        if (creation.replayed()) {
            return ResponseEntity.ok().header(REPLAYED_HEADER, "true").body(body);
        }
        return ResponseEntity.created(URI.create(ENDPOINT + "/" + body.caseId())).body(body);
    }

    @GetMapping(path = ENDPOINT + "/{caseId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public InspectionCaseResponse get(@PathVariable String caseId, HttpServletRequest request) {
        if (!CASE_ID.matcher(caseId).matches()) {
            throw new InspectionCaseException(Code.INVALID_CASE_ID, null);
        }
        return InspectionCaseResponse.from(service.get(principal(request), caseId));
    }

    private static String principal(HttpServletRequest request) {
        return request.getUserPrincipal() == null ? null : request.getUserPrincipal().getName();
    }
}
