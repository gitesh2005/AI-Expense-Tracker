package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.dto.AuthResponse;
import com.gitu.expense_tracker.dto.LoginRequest;
import com.gitu.expense_tracker.dto.RegisterRequest;
import com.gitu.expense_tracker.dto.UserResponse;
import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.exception.InvalidInputException;
import com.gitu.expense_tracker.exception.InvalidCredentialsException;
import com.gitu.expense_tracker.repository.UserRepository;
import com.gitu.expense_tracker.security.ApiRateLimits;
import com.gitu.expense_tracker.security.BrowserSessions;
import com.gitu.expense_tracker.security.JwtService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {

    private static final int BCRYPT_MAX_PASSWORD_BYTES = 72;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final ApiRateLimits rateLimits;
    private final BrowserSessions sessions;
    private final String unknownAccountPasswordHash;

    public AuthService(UserRepository userRepository, PasswordEncoder passwordEncoder, JwtService jwtService,
                       ApiRateLimits rateLimits, BrowserSessions sessions) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.rateLimits = rateLimits;
        this.sessions = sessions;
        this.unknownAccountPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public void register(RegisterRequest request) {
        if (!canHashPassword(request.password())) {
            throw new InvalidInputException("Password must be valid Unicode and at most 72 UTF-8 bytes");
        }

        User user = new User();
        user.setEmail(normalizeEmail(request.email()));
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setCreatedAt(Instant.now());
        try {
            user = userRepository.save(user);
        } catch (DuplicateKeyException ignored) {
            // The unique email index prevents overwrites and the public response is identical.
        }
    }

    public AuthResponse login(LoginRequest request) {
        User user = authenticate(request);
        return new AuthResponse(jwtService.generateToken(user.getId(), sessions.open(user.getId()).id()),
                UserResponse.from(user));
    }

    public User authenticate(LoginRequest request) {
        if (!canHashPassword(request.password())) {
            throw new InvalidCredentialsException();
        }

        String email = normalizeEmail(request.email());
        rateLimits.loginAccount(email);
        User user = userRepository.findByEmail(email).orElse(null);
        // Do comparable BCrypt work for a missing account before returning the same failure.
        String hash = user == null ? unknownAccountPasswordHash : user.getPasswordHash();
        boolean matches = passwordEncoder.matches(request.password(), hash);
        if (user == null || !matches) {
            throw new InvalidCredentialsException();
        }
        return user;
    }

    private boolean canHashPassword(String password) {
        return password != null
                && password.length() <= BCRYPT_MAX_PASSWORD_BYTES
                && StandardCharsets.UTF_8.newEncoder().canEncode(password)
                && password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_PASSWORD_BYTES;
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }
}
