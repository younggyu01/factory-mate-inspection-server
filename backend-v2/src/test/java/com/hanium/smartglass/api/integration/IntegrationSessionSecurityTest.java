package com.hanium.smartglass.api.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
class IntegrationSessionSecurityTest {
    private static final String USERNAME = "integration-test-" + UUID.randomUUID();
    private static final String PASSWORD = "synthetic-password-" + UUID.randomUUID();
    private static final String SESSION = "/api/v1/integration/session";
    private static final String CSRF = "/api/v1/security/csrf";
    private static final String PLACEMENT = "/api/v1/integration/placement-validations";
    private static final String ASSET = "/ui/security-test-fixture.txt";
    private static final String CONTEXT = HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY;

    @Autowired
    MockMvc mvc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.security.user.name", () -> USERNAME);
        registry.add("spring.security.user.password", () -> PASSWORD);
        registry.add("app.integrations.simulation.enabled", () -> false);
        registry.add("app.integrations.placement.enabled", () -> false);
    }

    @Test
    void csrfBootstrapDoesNotPersistBasicAuthentication() throws Exception {
        Tokens before = csrfToken(null, true);
        assertThat(before.session().getAttribute(CONTEXT)).isNull();
        mvc.perform(get(SESSION).session(before.session())).andExpect(status().isUnauthorized());
        mvc.perform(get(CSRF).session(before.session())).andExpect(status().isUnauthorized());
    }

    @Test
    void loginRotatesSessionSavesAnErasedPrincipalAndRejectsTheOldCsrfToken() throws Exception {
        Tokens before = csrfToken(null, true);
        String oldId = before.session().getId();
        mvc.perform(post(SESSION).session(before.session()).header(before.header(), before.token())
                        .with(httpBasic(USERNAME, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.username").value(USERNAME));
        assertThat(before.session().getId()).isNotEqualTo(oldId);
        var context = (SecurityContext) before.session().getAttribute(CONTEXT);
        assertThat(context.getAuthentication().getCredentials() == null).isTrue();
        assertThat(((UserDetails) context.getAuthentication().getPrincipal()).getPassword() == null).isTrue();
        mvc.perform(get(SESSION).session(before.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value(USERNAME));
        mvc.perform(post(PLACEMENT).session(before.session()).header(before.header(), before.token())
                        .contentType("application/json").content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isForbidden());
        Tokens fresh = csrfToken(before.session(), false);
        mvc.perform(post(PLACEMENT).session(fresh.session()).header(fresh.header(), fresh.token())
                        .contentType("application/json").content(PreparedPlacementRequestTest.VALID))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void bootstrapRequiresCsrfAndInvalidCredentialsNeverCreateAuthentication() throws Exception {
        Tokens before = csrfToken(null, true);
        mvc.perform(post(SESSION).session(before.session()).with(httpBasic(USERNAME, PASSWORD)))
                .andExpect(status().isForbidden());
        mvc.perform(post(SESSION).session(before.session()).header(before.header(), "invalid")
                        .with(httpBasic(USERNAME, PASSWORD)))
                .andExpect(status().isForbidden());
        mvc.perform(post(SESSION).session(before.session()).header(before.header(), before.token())
                        .with(httpBasic(USERNAME, PASSWORD + "-wrong")))
                .andExpect(status().isUnauthorized());
        assertThat(before.session().getAttribute(CONTEXT)).isNull();
    }

    @Test
    void samePrincipalCookieCannotMakeAWrongPasswordSucceed() throws Exception {
        Tokens active = login();
        mvc.perform(post(SESSION).session(active.session()).header(active.header(), active.token())
                        .with(httpBasic(USERNAME, PASSWORD + "-wrong")))
                .andExpect(status().isUnauthorized());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Bearer synthetic-only", "Basic !!!"})
    void cookieAloneOrNonBasicCredentialsCannotBootstrapAnotherLogin(String authorization) throws Exception {
        Tokens active = login();
        var request = post(SESSION).session(active.session()).header(active.header(), active.token());
        if (!authorization.isEmpty()) {
            request.header("Authorization", authorization);
        }
        mvc.perform(request).andExpect(status().isUnauthorized());
    }

    @Test
    void rejectedLogoutPreservesSessionAndSuccessfulLogoutInvalidatesAndExpiresCookie() throws Exception {
        Tokens active = login();
        mvc.perform(delete(SESSION).session(active.session())).andExpect(status().isForbidden());
        mvc.perform(delete(SESSION).session(active.session()).header(active.header(), "invalid"))
                .andExpect(status().isForbidden());
        mvc.perform(get(SESSION).session(active.session())).andExpect(status().isOk());
        MvcResult logout = mvc.perform(delete(SESSION).session(active.session())
                        .header(active.header(), active.token()))
                .andExpect(status().isNoContent()).andReturn();
        assertThat(active.session().isInvalid()).isTrue();
        var expired = logout.getResponse().getCookie("JSESSIONID");
        assertThat(expired).isNotNull();
        assertThat(expired.getMaxAge()).isZero();
        assertThat(expired.getPath()).isEqualTo("/");
        mvc.perform(get(SESSION).cookie(expired)).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyGetUiAssetsIsPublicAndOtherApplicationRoutesRemainProtected() throws Exception {
        mvc.perform(get(ASSET)).andExpect(status().isOk())
                .andExpect(content().string("integration security fixture\n"));
        mvc.perform(get("/")).andExpect(status().isUnauthorized());
        mvc.perform(get(SESSION)).andExpect(status().isUnauthorized());
        mvc.perform(get(CSRF)).andExpect(status().isUnauthorized());
        mvc.perform(post(ASSET).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(head(ASSET)).andExpect(status().isUnauthorized());
        mvc.perform(options(ASSET)).andExpect(status().isUnauthorized());
    }

    @Test
    void crossOriginRequestsDoNotAcquirePermissiveCorsHeaders() throws Exception {
        mvc.perform(get(ASSET).header("Origin", "https://untrusted.invalid"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
        mvc.perform(options(SESSION).header("Origin", "https://untrusted.invalid")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    @Test
    void xhrUnauthorizedResponsesDoNotChallengeButExistingBasicClientsStillDo() throws Exception {
        mvc.perform(get(SESSION).header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("WWW-Authenticate"));
        mvc.perform(get(CSRF).header("X-Requested-With", "XMLHttpRequest")
                        .with(httpBasic(USERNAME, PASSWORD + "-wrong")))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("WWW-Authenticate"));
        Tokens active = login();
        mvc.perform(post(SESSION).session(active.session()).header(active.header(), active.token())
                        .header("X-Requested-With", "XMLHttpRequest").with(httpBasic(USERNAME, PASSWORD + "-wrong")))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("WWW-Authenticate"));
        mvc.perform(get(CSRF)).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Realm\", charset=\"UTF-8\""));
        mvc.perform(get("/")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Realm\", charset=\"UTF-8\""));
    }

    @Test
    void uiMissesAndFaviconCannotOpenNativeLoginAndErrorRouteStaysProtected() throws Exception {
        mvc.perform(get("/ui/missing.css")).andExpect(status().isNotFound())
                .andExpect(header().doesNotExist("WWW-Authenticate"));
        mvc.perform(get("/ui/")).andExpect(status().isFound())
                .andExpect(header().string("Location", "/ui/login.html"))
                .andExpect(header().doesNotExist("WWW-Authenticate"));
        mvc.perform(get("/favicon.ico")).andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("WWW-Authenticate"));
        mvc.perform(get("/error")).andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Realm\", charset=\"UTF-8\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", CSRF})
    void htmlNavigationRetainsExistingBasicChallenge(String path) throws Exception {
        mvc.perform(get(path).accept("text/html"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Realm\", charset=\"UTF-8\""));
        mvc.perform(get(path).header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Realm\", charset=\"UTF-8\""));
        mvc.perform(get(path).accept("text/html").with(httpBasic(USERNAME, PASSWORD + "-wrong")))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Realm\", charset=\"UTF-8\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/", CSRF})
    void xhrHtmlRequestsStillDoNotChallenge(String path) throws Exception {
        mvc.perform(get(path).accept("text/html").header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("WWW-Authenticate"));
        mvc.perform(get(path).accept("text/html").header("X-Requested-With", "XMLHttpRequest")
                        .with(httpBasic(USERNAME, PASSWORD + "-wrong")))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("WWW-Authenticate"));
    }

    @Test
    void faviconHtmlExceptionIsLimitedToExactGetPathIncludingContextPath() throws Exception {
        mvc.perform(get("/favicon.ico").accept("text/html"))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("WWW-Authenticate"));
        mvc.perform(get("/mounted/favicon.ico").contextPath("/mounted").accept("text/html"))
                .andExpect(status().isUnauthorized()).andExpect(header().doesNotExist("WWW-Authenticate"));
        mvc.perform(head("/favicon.ico").accept("text/html"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Realm\", charset=\"UTF-8\""));
        mvc.perform(post("/favicon.ico").accept("text/html").with(csrf()))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Realm\", charset=\"UTF-8\""));
        mvc.perform(get("/nested/favicon.ico").accept("text/html"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Basic realm=\"Realm\", charset=\"UTF-8\""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/ui/%2e%2e/application.properties", "/ui/asset;jsessionid=forged"})
    void encodedTraversalAndPathParametersAreRejected(String path) throws Exception {
        mvc.perform(get(java.net.URI.create(path))).andExpect(status().isBadRequest());
    }

    private Tokens login() throws Exception {
        Tokens before = csrfToken(null, true);
        mvc.perform(post(SESSION).session(before.session()).header(before.header(), before.token())
                        .with(httpBasic(USERNAME, PASSWORD)))
                .andExpect(status().isOk());
        return csrfToken(before.session(), false);
    }

    private Tokens csrfToken(MockHttpSession session, boolean basic) throws Exception {
        var request = get(CSRF);
        if (session != null) {
            request.session(session);
        }
        if (basic) {
            request.with(httpBasic(USERNAME, PASSWORD));
        }
        MvcResult result = mvc.perform(request).andExpect(status().isOk()).andReturn();
        String json = result.getResponse().getContentAsString();
        return new Tokens((MockHttpSession) result.getRequest().getSession(false),
                JsonPath.read(json, "$.headerName"), JsonPath.read(json, "$.token"));
    }

    private record Tokens(MockHttpSession session, String header, String token) {}
}
