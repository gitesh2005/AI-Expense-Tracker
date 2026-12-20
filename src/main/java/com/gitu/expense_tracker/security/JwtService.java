package com.gitu.expense_tracker.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import io.jsonwebtoken.security.MacAlgorithm;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {

    private static final String ISSUER = "ai-expense-tracker";
    private static final String AUDIENCE = "ai-expense-tracker-api";
    private static final int MAX_TOKEN_LENGTH = 4096;
    private static final Duration MAX_EXPIRATION = Duration.ofHours(24);

    private final SecretKey signingKey;
    private final MacAlgorithm signingAlgorithm;
    private final JwtParser parser;
    private final Duration expiration;

    public JwtService(@Value("${security.jwt.secret:}") String secret,
                      @Value("${security.jwt.expiration:3600}") long expirationSeconds) {
        if (expirationSeconds < 1 || expirationSeconds > MAX_EXPIRATION.toSeconds()) {
            throw new IllegalArgumentException("JWT_EXPIRATION_SECONDS must be between 1 and 86400");
        }
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("JWT_SECRET must be configured");
        }
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must contain at least 32 UTF-8 bytes");
        }

        this.expiration = Duration.ofSeconds(expirationSeconds);
        this.signingKey = Keys.hmacShaKeyFor(keyBytes);
        this.signingAlgorithm = switch (signingKey.getAlgorithm()) {
            case "HmacSHA512" -> Jwts.SIG.HS512;
            case "HmacSHA384" -> Jwts.SIG.HS384;
            default -> Jwts.SIG.HS256;
        };
        this.parser = Jwts.parser()
                .keyLocator(header -> {
                    if (!(header instanceof JwsHeader) || !signingAlgorithm.getId().equals(header.getAlgorithm())) {
                        throw new UnsupportedJwtException("Unexpected bearer signing algorithm");
                    }
                    return signingKey;
                })
                .requireIssuer(ISSUER)
                .requireAudience(AUDIENCE)
                .build();
    }

    public String generateToken(String subject) {
        return generateToken(subject, null);
    }

    public String generateToken(String subject, String sessionId) {
        return generateToken(subject, sessionId, null);
    }

    public String generateToken(String subject, String sessionId, String credentialVersion) {
        Instant now = Instant.now();
        requireSubject(subject);
        Duration lifetime = sessionId != null && expiration.compareTo(Duration.ofMinutes(15)) > 0
                ? Duration.ofMinutes(15) : expiration;
        var builder = Jwts.builder()
                .issuer(ISSUER)
                .audience().add(AUDIENCE).and()
                .subject(subject)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(lifetime)));
        if (sessionId != null) builder.claim("sid", sessionId);
        if (credentialVersion != null) builder.claim("cv", credentialVersion);
        return builder.signWith(signingKey, signingAlgorithm).compact();
    }

    public String parseSubject(String token) {
        return parseBearer(token).subject();
    }

    Bearer parseBearer(String token) {
        if (token == null || token.isBlank() || token.length() > MAX_TOKEN_LENGTH) {
            throw new MalformedJwtException("Invalid bearer token length");
        }

        Claims claims = parser.parseSignedClaims(token).getPayload();
        requireSubject(claims.getSubject());
        Date issuedAt = claims.getIssuedAt();
        Date expiresAt = claims.getExpiration();
        Instant now = Instant.now();
        if (issuedAt == null || expiresAt == null
                || issuedAt.toInstant().isAfter(now)
                || !expiresAt.toInstant().isAfter(now)
                || !expiresAt.after(issuedAt)
                || Duration.between(issuedAt.toInstant(), expiresAt.toInstant()).compareTo(expiration) > 0) {
            throw new MalformedJwtException("Invalid bearer token lifetime");
        }
        String sessionId = claims.get("sid", String.class);
        if (sessionId != null && !BrowserSessions.validId(sessionId)) {
            throw new MalformedJwtException("Invalid bearer session");
        }
        return new Bearer(claims.getSubject(), sessionId, claims.get("cv", String.class));
    }

    record Bearer(String subject, String sessionId, String credentialVersion) {
    }

    private static void requireSubject(String subject) {
        if (subject == null || subject.isBlank() || subject.length() > 128 || !subject.equals(subject.strip())) {
            throw new MalformedJwtException("Invalid bearer token subject");
        }
    }
}
