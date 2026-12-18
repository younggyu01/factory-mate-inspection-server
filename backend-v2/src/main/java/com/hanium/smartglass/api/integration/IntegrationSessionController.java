package com.hanium.smartglass.api.integration;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.www.BasicAuthenticationConverter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.CsrfLogoutHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Explicit session bootstrap. Existing Basic authentication itself remains request-scoped. */
@RestController
@RequestMapping("/api/v1/integration/session")
public class IntegrationSessionController {
    private final AuthenticationManager authenticationManager;
    private final BasicAuthenticationConverter basic = new BasicAuthenticationConverter();
    // Same default attribute names as the existing SecurityFilterChain's repositories.
    private final HttpSessionSecurityContextRepository contexts = new HttpSessionSecurityContextRepository();
    private final HttpSessionCsrfTokenRepository csrf = new HttpSessionCsrfTokenRepository();
    private final ChangeSessionIdAuthenticationStrategy fixation = new ChangeSessionIdAuthenticationStrategy();
    private final CsrfAuthenticationStrategy csrfRotation = new CsrfAuthenticationStrategy(csrf);
    private final SecurityContextLogoutHandler logout = new SecurityContextLogoutHandler();
    private final CsrfLogoutHandler csrfLogout = new CsrfLogoutHandler(csrf);
    private final CookieClearingLogoutHandler cookies = new CookieClearingLogoutHandler("JSESSIONID");

    public IntegrationSessionController(AuthenticationConfiguration configuration) throws Exception {
        // Do not define an AuthenticationManager/provider/UserDetailsService bean: Boot's user must remain active.
        this.authenticationManager = configuration.getAuthenticationManager();
        contexts.setDisableUrlRewriting(true);
        logout.setSecurityContextRepository(contexts);
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> login(HttpServletRequest request, HttpServletResponse response) {
        UsernamePasswordAuthenticationToken supplied = null;
        try {
            supplied = basic.convert(request);
            if (supplied == null) { return unauthorized(request); }
            // BasicAuthenticationFilter may reuse a same-name session; always check the submitted password here.
            Authentication authenticated = authenticationManager.authenticate(supplied);
            fixation.onAuthentication(authenticated, request, response);
            csrfRotation.onAuthentication(authenticated, request, response);
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authenticated);
            SecurityContextHolder.setContext(context);
            contexts.saveContext(context, request, response);
            return ResponseEntity.ok(new SessionView(true, authenticated.getName()));
        } catch (AuthenticationException exception) {
            return unauthorized(request);
        } finally {
            if (supplied != null) { supplied.eraseCredentials(); }
        }
    }

    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public SessionView session(Authentication authentication) {
        return new SessionView(true, authentication.getName());
    }

    @DeleteMapping
    public ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) {
        csrfLogout.logout(request, response, authentication);
        logout.logout(request, response, authentication);
        cookies.logout(request, response, authentication);
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<ProblemDetail> unauthorized(HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                "Valid Basic credentials are required to establish a session.");
        problem.setProperty("errorCode", "INVALID_SESSION_CREDENTIALS");
        var response = ResponseEntity.status(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (!"XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
            response.header(HttpHeaders.WWW_AUTHENTICATE, "Basic realm=\"Realm\", charset=\"UTF-8\"");
        }
        return response.body(problem);
    }

    /** UI view selection does not create backend roles or authorities. */
    public record SessionView(boolean authenticated, String username) {}
}
