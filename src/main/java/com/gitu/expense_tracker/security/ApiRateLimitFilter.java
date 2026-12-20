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
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

final class ApiRateLimitFilter extends OncePerRequestFilter {
    private static final PathPatternRequestMatcher.Builder PATHS = PathPatternRequestMatcher.withDefaults();
    private static final PathPatternRequestMatcher LOGIN = PATHS.matcher(HttpMethod.POST, "/api/auth/login");
    private static final PathPatternRequestMatcher BROWSER_LOGIN = PATHS.matcher(HttpMethod.POST, "/api/auth/browser/login");
    private static final PathPatternRequestMatcher BROWSER_REFRESH = PATHS.matcher(HttpMethod.POST,
            "/api/auth/browser/{id}/refresh");
    private static final PathPatternRequestMatcher REGISTER = PATHS.matcher(HttpMethod.POST, "/api/auth/register");
    private static final java.util.List<PathPatternRequestMatcher> RECOVERY = java.util.List.of(
            PATHS.matcher(HttpMethod.POST, "/api/auth/forgot-password"),
            PATHS.matcher(HttpMethod.POST, "/api/auth/reset-password"),
            PATHS.matcher(HttpMethod.POST, "/api/auth/verify-email"));
    private static final PathPatternRequestMatcher API = PATHS.matcher("/api/**");
    private static final PathPatternRequestMatcher HEALTH = PATHS.matcher("/api/health");
    private static final PathPatternRequestMatcher CREATE = PATHS.matcher(HttpMethod.POST, "/api/expenses");
    private static final PathPatternRequestMatcher RECEIPT = PATHS.matcher(HttpMethod.POST, "/api/expenses/receipt-preview");
    private static final PathPatternRequestMatcher INSIGHTS = PATHS.matcher("/api/expenses/insights");
    private static final PathPatternRequestMatcher EXPORT = PATHS.matcher("/api/expenses/export");
    private static final PathPatternRequestMatcher ARCHIVE = PATHS.matcher(HttpMethod.DELETE, "/api/expenses");

    private final ApiRateLimits limits;
    private final ObjectMapper json;
    private final ClientPeer clientPeer;

    ApiRateLimitFilter(ApiRateLimits limits, ObjectMapper json, ClientPeer clientPeer) {
        this.limits = limits;
        this.json = json;
        this.clientPeer = clientPeer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        ApiRateLimits.Permit permit;
        try {
            permit = check(request);
        } catch (RateLimitExceededException exception) {
            response.setHeader(HttpHeaders.RETRY_AFTER, Integer.toString(exception.retryAfterSeconds()));
            ApiError.write(request, response, json, HttpStatus.TOO_MANY_REQUESTS, RateLimitExceededException.MESSAGE);
            return;
        } catch (DataAccessResourceFailureException | QueryTimeoutException ignored) {
            SecurityEvents.DATABASE_UNAVAILABLE.record();
            ApiError.write(request, response, json, HttpStatus.SERVICE_UNAVAILABLE, ApiError.DATABASE_UNAVAILABLE);
            return;
        }
        try (permit) {
            chain.doFilter(request, response);
        }
    }

    private ApiRateLimits.Permit check(HttpServletRequest request) {
        if (LOGIN.matches(request) || BROWSER_LOGIN.matches(request)) {
            limits.loginPeer(clientPeer.resolve(request));
            return null;
        }
        if (REGISTER.matches(request)) {
            limits.registrationPeer(clientPeer.resolve(request));
            return null;
        }
        if (RECOVERY.stream().anyMatch(matcher -> matcher.matches(request))) {
            limits.recoveryPeer(clientPeer.resolve(request));
            return null;
        }
        if (BROWSER_REFRESH.matches(request)) {
            limits.refreshPeer(clientPeer.resolve(request));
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
