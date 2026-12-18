package com.hanium.smartglass.api.analyze;

import com.hanium.smartglass.api.analyze.dto.AnalyzeExperimentResponse;
import com.hanium.smartglass.application.analyze.AnalyzeExperimentService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/demo/experiments")
public class AnalyzeExperimentController {

    private final AnalyzeExperimentService analyzeExperimentService;

    public AnalyzeExperimentController(AnalyzeExperimentService analyzeExperimentService) {
        this.analyzeExperimentService = analyzeExperimentService;
    }

    @PostMapping(
            path = "/analyze",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public AnalyzeExperimentResponse analyze(
            @RequestParam(name = "equipmentId", required = false) String equipmentId,
            @RequestParam(name = "file", required = false) MultipartFile file,
            @RequestParam(name = "correlationId", required = false) String correlationId
    ) {
        return analyzeExperimentService.analyze(equipmentId, file, correlationId);
    }
}
