package com.gitu.expense_tracker.controller;

import com.gitu.expense_tracker.exception.InvalidInputException;

import com.gitu.expense_tracker.dto.AuthResponse;
import com.gitu.expense_tracker.dto.LoginRequest;
import com.gitu.expense_tracker.dto.RegisterRequest;
import com.gitu.expense_tracker.service.AuthService;
import com.gitu.expense_tracker.security.BrowserSessions;
import com.gitu.expense_tracker.security.UserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final BrowserSessions sessions;

    public AuthController(AuthService authService, BrowserSessions sessions) {
        this.authService = authService;
        this.sessions = sessions;
    }

    @PostMapping("/register")
    public ResponseEntity<Void> register(@Valid @RequestBody RegisterRequest request) {
        if (request == null) {
            throw new InvalidInputException("Request body is required");
        }
        authService.register(request);
        return ResponseEntity.accepted().build();
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        if (request == null) {
            throw new InvalidInputException("Request body is required");
        }
        return authService.login(request);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal UserPrincipal user) {
        sessions.revokeForOwner(user.sessionId(), user.id());
        return ResponseEntity.noContent().build();
    }
}
