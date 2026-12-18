package com.hanium.smartglass.config.integration;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/** Resolve only public UI resource misses before a container ERROR dispatch to the protected /error route. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public final class UiResourceExceptionResolver implements HandlerExceptionResolver {
    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
            Object handler, Exception exception) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (!(exception instanceof NoResourceFoundException) || !request.getMethod().equals("GET")
                || !path.startsWith("/ui/")) {
            return null;
        }
        response.setStatus(HttpServletResponse.SC_NOT_FOUND);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        try {
            response.getWriter().write("{\"type\":\"about:blank\",\"title\":\"Not Found\",\"status\":404,\"detail\":\"UI resource not found.\"}");
        } catch (IOException exceptionWhileWriting) {
            // The caller disconnected; do not expose an internal exception or trigger another error dispatch.
        }
        return new ModelAndView();
    }
}
