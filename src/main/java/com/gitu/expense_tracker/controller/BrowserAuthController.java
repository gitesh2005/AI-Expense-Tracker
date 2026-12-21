package com.gitu.expense_tracker.controller;

import com.gitu.expense_tracker.dto.AuthResponse;
import com.gitu.expense_tracker.dto.LoginRequest;
import com.gitu.expense_tracker.dto.UserResponse;
import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.exception.InvalidCredentialsException;
import com.gitu.expense_tracker.repository.UserRepository;
import com.gitu.expense_tracker.security.BrowserSessions;
import com.gitu.expense_tracker.security.JwtService;
import com.gitu.expense_tracker.service.AuthService;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.security.access.AccessDeniedException;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

@RestController
@RequestMapping("/api/auth/browser")
public class BrowserAuthController {
    private static final String COOKIE = "__Secure-expense-refresh";
    private final AuthService auth;
    private final BrowserSessions sessions;
    private final JwtService jwt;
    private final UserRepository users;
    private final UrlBasedCorsConfigurationSource cors;

    public BrowserAuthController(AuthService auth, BrowserSessions sessions, JwtService jwt,
                                 UserRepository users, UrlBasedCorsConfigurationSource cors) {
        this.auth = auth;
        this.sessions = sessions;
        this.jwt = jwt;
        this.users = users;
        this.cors = cors;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest login, HttpServletRequest request) {
        requireBrowser(request);
        User user = auth.authenticate(login);
        return response(user, sessions.open(user.getId(), user.getCredentialVersion()));
    }

    @PostMapping("/{id}/refresh")
    public ResponseEntity<AuthResponse> refresh(@PathVariable String id, @RequestBody Renewal renewal,
                                                HttpServletRequest request) {
        requireBrowser(request);
        BrowserSessions.Issued issued = sessions.renew(id, credential(request), renewal.attempt());
        User user = users.findById(issued.owner()).orElseThrow(InvalidCredentialsException::new);
        return response(user, issued);
    }

    @PostMapping("/{id}/logout")
    public ResponseEntity<Void> logout(@PathVariable String id, HttpServletRequest request) {
        requireBrowser(request);
        if (!BrowserSessions.validId(id)) throw new InvalidCredentialsException();
        try {
            sessions.revoke(id, credential(request));
        } catch (InvalidCredentialsException ignored) {
            // Repeated logout remains idempotent and clears any stale browser cookie.
        }
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie(id, "", Duration.ZERO)).build();
    }

    private void requireBrowser(HttpServletRequest request) {
        var origins = Collections.list(request.getHeaders(HttpHeaders.ORIGIN));
        var marker = Collections.list(request.getHeaders("X-Expense-Session"));
        var policy = cors.getCorsConfiguration(request);
        // The Netlify path is same-origin. Direct cross-origin credentialed requests stay disabled.
        if (origins.size() != 1 || !marker.equals(List.of("1")) || policy == null
                || policy.getAllowedOrigins() == null || !policy.getAllowedOrigins().contains(origins.getFirst())) {
            throw new AccessDeniedException("Session request is forbidden");
        }
    }

    private String credential(HttpServletRequest request) {
        String value = null;
        if (request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (!COOKIE.equals(cookie.getName())) continue;
                if (value != null) throw new InvalidCredentialsException();
                value = cookie.getValue();
            }
        }
        return value;
    }

    private ResponseEntity<AuthResponse> response(User user, BrowserSessions.Issued issued) {
        if (!Objects.equals(user.getCredentialVersion(), issued.credentialVersion())) {
            throw new InvalidCredentialsException();
        }
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE,
                        cookie(issued.id(), issued.credential(), issued.remaining()))
                .body(new AuthResponse(jwt.generateToken(user.getId(), issued.id(), issued.credentialVersion()), UserResponse.from(user)));
    }

    private String cookie(String id, String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value).secure(true).httpOnly(true).sameSite("Strict")
                .path("/api/auth/browser/" + id).maxAge(maxAge).build().toString();
    }

    record Renewal(String attempt) {
    }
}
