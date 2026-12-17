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

public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final ObjectMapper json;

    public JwtAuthenticationFilter(JwtService jwtService, UserRepository userRepository, ObjectMapper json) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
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
                String subject = jwtService.parseSubject(authorization.substring(7).trim());
                User user = userRepository.findById(subject).orElse(null);
                if (user != null) {
                    UserPrincipal principal = new UserPrincipal(user.getId(), user.getEmail());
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
