package com.hanium.smartglass.config;

import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.www.BasicAuthenticationEntryPoint;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        var basicChallenge = new BasicAuthenticationEntryPoint();
        basicChallenge.setRealmName("Realm");
        basicChallenge.afterPropertiesSet();
        var silentUnauthorized = new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED);

        http
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(EndpointRequest.to(HealthEndpoint.class)).permitAll()
                        .requestMatchers(HttpMethod.GET, "/ui/**").permitAll()
                        .anyRequest().authenticated()
                )
                // One entry point preserves the Basic fallback for HTML navigation as well as API clients.
                .httpBasic(basic -> basic.authenticationEntryPoint((request, response, failure) -> {
                    boolean favicon = request.getMethod().equals("GET")
                            && request.getRequestURI().equals(request.getContextPath() + "/favicon.ico");
                    if (favicon || "XMLHttpRequest".equals(request.getHeader("X-Requested-With"))) {
                        silentUnauthorized.commence(request, response, failure);
                    } else {
                        basicChallenge.commence(request, response, failure);
                    }
                }));

        return http.build();
    }
}
