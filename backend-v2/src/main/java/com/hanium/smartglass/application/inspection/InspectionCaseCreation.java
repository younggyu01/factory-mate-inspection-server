package com.hanium.smartglass.application.inspection;

import com.hanium.smartglass.domain.inspection.InspectionCase;

public record InspectionCaseCreation(InspectionCase inspectionCase, boolean replayed) {
}
