package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.exception.ApiError;
import com.gitu.expense_tracker.repository.UserRepository;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Enumeration;
import java.util.List;
import java.util.Objects;

public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final BrowserSessions sessions;
    private final ObjectMapper json;

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository,
                                   BrowserSessions sessions, ObjectMapper json) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.sessions = sessions;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        Enumeration<String> headers = request.getHeaders(HttpHeaders.AUTHORIZATION);
        String authorization = headers.hasMoreElements() ? headers.nextElement() : "";
        if (headers.hasMoreElements()) {
            SecurityEvents.INVALID_BEARER.record();
        } else if (authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            try {
                var bearer = jwtService.parseBearer(authorization.substring(7).trim());
                User user = bearer.sessionId() == null || sessions.authorize(bearer.sessionId(), bearer.subject())
                        ? userRepository.findById(bearer.subject()).orElse(null) : null;
                if (user != null && Objects.equals(user.getCredentialVersion(), bearer.credentialVersion())) {
                    UserPrincipal principal = new UserPrincipal(user.getId(), user.getEmail(), bearer.sessionId());
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(principal, null, List.of());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } else {
                    SecurityEvents.INVALID_BEARER.record();
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                SecurityEvents.INVALID_BEARER.record();
            } catch (DataAccessResourceFailureException | QueryTimeoutException ignored) {
                SecurityEvents.DATABASE_UNAVAILABLE.record();
                ApiError.write(request, response, json, HttpStatus.SERVICE_UNAVAILABLE, ApiError.DATABASE_UNAVAILABLE);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }
}
