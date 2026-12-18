package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.exception.ApiError;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.UUID;

import static org.springframework.http.HttpMethod.POST;

public final class ApiRequestFilter extends OncePerRequestFilter {
    public static final String REQUEST_ID_HEADER = "X-Request-ID";
    private static final String REQUEST_ID = "requestId";
    private static final PathPatternRequestMatcher LOGIN =
            PathPatternRequestMatcher.withDefaults().matcher(POST, "/api/auth/login");
    private final ObjectMapper json;

    ApiRequestFilter(ObjectMapper json) {
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String requestId = UUID.randomUUID().toString();
        response.setHeader(REQUEST_ID_HEADER, requestId);
        try (var ignored = MDC.putCloseable(REQUEST_ID, requestId)) {
            try {
                chain.doFilter(request, response);
            } catch (RuntimeException | ServletException exception) {
                if (response.isCommitted()) {
                    SecurityEvents.REQUEST_FAILED.record();
                    throw new ServletException(ApiError.UNEXPECTED);
                }
                response.resetBuffer();
                ApiError.write(request, response, json, HttpStatus.INTERNAL_SERVER_ERROR, ApiError.UNEXPECTED);
            }
            recordOutcome(request, response.getStatus());
        }
    }

    private static void recordOutcome(HttpServletRequest request, int status) {
        switch (status) {
            case 400, 413, 415, 422 -> SecurityEvents.INPUT_REJECTED.record();
            case 401 -> {
                if (LOGIN.matches(request) || (POST.matches(request.getMethod())
                        && request.getRequestURI().equals("/api/auth/browser/login"))) {
                    SecurityEvents.LOGIN_FAILED.record();
                } else {
                    SecurityEvents.AUTHENTICATION_REQUIRED.record();
                }
            }
            case 403 -> SecurityEvents.ACCESS_DENIED.record();
            case 429 -> SecurityEvents.RATE_LIMITED.record();
            case 500 -> SecurityEvents.REQUEST_FAILED.record();
            default -> { }
        }
    }
}
