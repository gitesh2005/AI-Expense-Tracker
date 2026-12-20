package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.exception.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

final class ReleaseMaintenanceFilter extends OncePerRequestFilter {
    private static final PathPatternRequestMatcher HEALTH = PathPatternRequestMatcher.withDefaults().matcher("/api/health");
    private final ObjectMapper json;

    ReleaseMaintenanceFilter(ObjectMapper json) {
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (HEALTH.matches(request) && (HttpMethod.GET.matches(request.getMethod()) || HttpMethod.HEAD.matches(request.getMethod()))) {
            chain.doFilter(request, response);
            return;
        }
        // Authentication on a protected read can update a browser session, so only health passes.
        response.setHeader(HttpHeaders.RETRY_AFTER, "120");
        ApiError.write(request, response, json, HttpStatus.SERVICE_UNAVAILABLE,
                "The application is temporarily unavailable for maintenance");
    }
}
