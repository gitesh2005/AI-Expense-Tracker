package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.exception.ApiError;
import com.gitu.expense_tracker.exception.RateLimitExceededException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;

final class ApiRateLimitFilter extends OncePerRequestFilter {
    private static final PathPatternRequestMatcher.Builder PATHS = PathPatternRequestMatcher.withDefaults();
    private static final PathPatternRequestMatcher LOGIN = PATHS.matcher(HttpMethod.POST, "/api/auth/login");
    private static final PathPatternRequestMatcher REGISTER = PATHS.matcher(HttpMethod.POST, "/api/auth/register");
    private static final PathPatternRequestMatcher API = PATHS.matcher("/api/**");
    private static final PathPatternRequestMatcher HEALTH = PATHS.matcher("/api/health");
    private static final PathPatternRequestMatcher CREATE = PATHS.matcher(HttpMethod.POST, "/api/expenses");
    private static final PathPatternRequestMatcher RECEIPT = PATHS.matcher(HttpMethod.POST, "/api/expenses/from-screenshot");
    private static final PathPatternRequestMatcher INSIGHTS = PATHS.matcher("/api/expenses/insights");
    private static final PathPatternRequestMatcher EXPORT = PATHS.matcher("/api/expenses/export");
    private static final PathPatternRequestMatcher ARCHIVE = PATHS.matcher(HttpMethod.DELETE, "/api/expenses");

    private final ApiRateLimits limits;
    private final ObjectMapper json;

    ApiRateLimitFilter(ApiRateLimits limits, ObjectMapper json) {
        this.limits = limits;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ApiRateLimits.Permit permit;
        try {
            permit = check(request);
        } catch (RateLimitExceededException exception) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
            response.setHeader(HttpHeaders.RETRY_AFTER, Integer.toString(exception.retryAfterSeconds()));
            ApiError body = new ApiError(Instant.now(), 429, HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                    RateLimitExceededException.MESSAGE, request.getRequestURI(), Map.of());
            response.getWriter().write(json.writeValueAsString(body));
            return;
        }
        try (permit) {
            chain.doFilter(request, response);
        }
    }

    private ApiRateLimits.Permit check(HttpServletRequest request) {
        if (LOGIN.matches(request)) {
            limits.loginPeer(request.getRemoteAddr());
            return null;
        }
        if (REGISTER.matches(request)) {
            limits.registrationPeer(request.getRemoteAddr());
            return null;
        }
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!API.matches(request) || HEALTH.matches(request) || HttpMethod.OPTIONS.matches(request.getMethod())
                || authentication == null || !(authentication.getPrincipal() instanceof UserPrincipal user)) {
            return null;
        }

        limits.authenticated(user.id());
        boolean read = HttpMethod.GET.matches(request.getMethod()) || HttpMethod.HEAD.matches(request.getMethod());
        if (CREATE.matches(request) || RECEIPT.matches(request) || (read && INSIGHTS.matches(request))) {
            return limits.ai(user.id());
        }
        if (ARCHIVE.matches(request) || (read && EXPORT.matches(request))) {
            return limits.bulk(user.id());
        }
        return null;
    }
}
