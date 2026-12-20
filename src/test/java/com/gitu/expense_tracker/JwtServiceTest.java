package com.gitu.expense_tracker;

import com.gitu.expense_tracker.security.JwtService;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JwtServiceTest {

    private static final String SUBJECT = "user-123";
    private static final String ISSUER = "ai-expense-tracker";
    private static final String AUDIENCE = "ai-expense-tracker-api";
    private final String secret = UUID.randomUUID().toString() + UUID.randomUUID();
    private final byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
    private final SecretKey key = Keys.hmacShaKeyFor(keyBytes);
    private final JwtService jwtService = new JwtService(secret, 3600);

    @Test
    void issuesMinimalFrontendCompatibleClaims() {
        String token = jwtService.generateToken(SUBJECT);
        var signed = Jwts.parser().verifyWith(key).build().parseSignedClaims(token);
        var claims = signed.getPayload();

        assertEquals(SUBJECT, jwtService.parseSubject(token));
        assertEquals(ISSUER, claims.getIssuer());
        assertEquals(Set.of(AUDIENCE), claims.getAudience());
        assertEquals(3600, claims.getExpiration().toInstant().getEpochSecond()
                - claims.getIssuedAt().toInstant().getEpochSecond());
        assertFalse(claims.containsKey("email"));
    }

    @Test
    void acceptsSupportedKeyLengthsWithOneConfiguredAlgorithmEach() {
        for (int length : new int[] {32, 48, 64}) {
            String keyMaterial = secret.substring(0, length);
            JwtService issuer = new JwtService(keyMaterial, 3600);
            assertEquals(SUBJECT, issuer.parseSubject(issuer.generateToken(SUBJECT)));
        }
    }

    @Test
    void refusesMissingBlankOrShortSecretsAtConstruction() {
        assertThrows(IllegalStateException.class, () -> new JwtService(null, 3600));
        assertThrows(IllegalStateException.class, () -> new JwtService(" ".repeat(40), 3600));
        assertThrows(IllegalStateException.class, () -> new JwtService("short", 3600));
    }

    @Test
    void refusesOutOfRangeExpirationAtConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new JwtService(secret, 0));
        assertThrows(IllegalArgumentException.class, () -> new JwtService(secret, 86401));
    }

    @Test
    void rejectsExpiredOrFutureIssuedTokens() {
        Instant now = Instant.now();
        rejects(claims().issuedAt(Date.from(now.minusSeconds(120)))
                .expiration(Date.from(now.minusSeconds(60))));
        rejects(claims().issuedAt(Date.from(now.plusSeconds(60))));
    }

    @Test
    void rejectsMissingOrInvalidRequiredClaims() {
        rejects(claims().issuer(null).audience().clear().and());
        rejects(claims().issuer(null));
        rejects(claims().issuer("other-issuer"));
        rejects(claims().audience().clear().add("other-api").and());
        rejects(claims().subject(null));
        rejects(claims().subject(" "));
        rejects(claims().issuedAt(null));
        rejects(claims().expiration(null));
        rejects(claims().expiration(Date.from(Instant.now().plusSeconds(7200))));
    }

    @Test
    void rejectsUnsignedMalformedOversizedAndDifferentKeyTokens() {
        assertThrows(JwtException.class, () -> jwtService.parseSubject(claims().compact()));
        assertThrows(JwtException.class, () -> jwtService.parseSubject("malformed"));
        assertThrows(JwtException.class, () -> jwtService.parseSubject("a".repeat(4097)));
        JwtService differentKey = new JwtService(UUID.randomUUID().toString() + UUID.randomUUID(), 3600);
        assertThrows(JwtException.class, () -> differentKey.parseSubject(jwtService.generateToken(SUBJECT)));
    }

    @Test
    void rejectsSignatureChangesAndUnconfiguredAlgorithm() {
        String token = jwtService.generateToken(SUBJECT);
        int signaturePosition = token.lastIndexOf('.') + 1;
        char newCharacter = token.charAt(signaturePosition) == 'A' ? 'B' : 'A';
        String changedToken = token.substring(0, signaturePosition) + newCharacter
                + token.substring(signaturePosition + 1);
        assertThrows(JwtException.class, () -> jwtService.parseSubject(changedToken));

        // This fixture uses the same bytes but a different supported HMAC algorithm.
        var alternateKey = new SecretKeySpec(keyBytes, "HmacSHA256");
        String alternateToken = claims().signWith(alternateKey, Jwts.SIG.HS256).compact();
        assertThrows(JwtException.class, () -> jwtService.parseSubject(alternateToken));
    }

    private JwtBuilder claims() {
        Instant now = Instant.now();
        return Jwts.builder().issuer(ISSUER).audience().add(AUDIENCE).and().subject(SUBJECT)
                .issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(60)));
    }

    private void rejects(JwtBuilder builder) {
        String token = builder.signWith(key).compact();
        assertThrows(JwtException.class, () -> jwtService.parseSubject(token));
    }
}
