package com.gitu.expense_tracker.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerMapping;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;

public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        Map<String, String> fieldErrors
) {
    public static final String UNEXPECTED = "An unexpected error occurred";
    public static final String DATABASE_UNAVAILABLE = "The service is temporarily unavailable";

    public static ApiError from(HttpServletRequest request, HttpStatus status, String message,
                                Map<String, String> fieldErrors) {
        Object mapping = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        String path = mapping instanceof String route && route.startsWith("/api/") && !route.contains("*")
                ? route : "/api";
        return new ApiError(Instant.now(), status.value(), status.getReasonPhrase(), message, path, fieldErrors);
    }

    public static void write(HttpServletRequest request, HttpServletResponse response, ObjectMapper json,
                             HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.getWriter().write(json.writeValueAsString(from(request, status, message, Map.of())));
    }
}
