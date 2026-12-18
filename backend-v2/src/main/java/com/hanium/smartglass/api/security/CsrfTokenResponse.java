package com.hanium.smartglass.api.security;

public record CsrfTokenResponse(
        String headerName,
        String parameterName,
        String token
) {
}
