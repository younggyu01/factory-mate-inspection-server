package com.hanium.smartglass.api.integration;

import java.net.URI;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Fixed entry prevents a readable classpath directory from being served as an application page. */
@RestController
public class UiEntryController {
    @GetMapping({"/ui", "/ui/"})
    public ResponseEntity<Void> entry(HttpServletRequest request) {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(request.getContextPath() + "/ui/login.html")).build();
    }
}
