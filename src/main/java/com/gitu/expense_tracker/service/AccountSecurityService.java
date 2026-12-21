package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.entity.User;
import com.gitu.expense_tracker.exception.InvalidCredentialsException;
import com.gitu.expense_tracker.exception.InvalidInputException;
import com.gitu.expense_tracker.repository.UserRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

@Service
public class AccountSecurityService {
    private static final Logger LOG = LoggerFactory.getLogger(AccountSecurityService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]{43}");
    private final MongoTemplate mongo;
    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final AccountMail mail;
    private final ThreadPoolExecutor delivery = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), new ThreadPoolExecutor.DiscardPolicy());

    AccountSecurityService(MongoTemplate mongo, UserRepository users, PasswordEncoder encoder, AccountMail mail) {
        this.mongo = mongo;
        this.users = users;
        this.encoder = encoder;
        this.mail = mail;
    }

    public enum Purpose {
        RESET("passwordReset", Duration.ofMinutes(30)), VERIFY("emailVerification", Duration.ofHours(24));

        final String hash;
        final String until;
        final Duration lifetime;

        Purpose(String prefix, Duration lifetime) {
            this.hash = prefix + "Hash";
            this.until = prefix + "Until";
            this.lifetime = lifetime;
        }
    }

    public void request(String address, Purpose purpose) {
        if (mail.enabled()) {
            // A known account, unknown account and throttled worker queue have the same public response.
            delivery.execute(() -> issue(AuthService.normalizeEmail(address), purpose));
        }
    }

    private void issue(String email, Purpose purpose) {
        try {
            byte[] random = new byte[32];
            RANDOM.nextBytes(random);
            String token = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
            String hash = digest(token);
            Instant now = Instant.now();
            Criteria eligible = Criteria.where("email").is(email);
            if (purpose == Purpose.VERIFY) eligible.and("emailVerifiedAt").is(null);
            Query available = Query.query(new Criteria().andOperator(eligible,
                    new Criteria().orOperator(Criteria.where(purpose.until).is(null), Criteria.where(purpose.until).lte(now))));
            if (mongo.updateFirst(available, new Update().set(purpose.hash, hash).set(purpose.until, now.plus(purpose.lifetime)), User.class)
                    .getModifiedCount() != 1) return;
            try {
                mail.send(email, purpose, token);
            } catch (IOException | InterruptedException | RuntimeException failure) {
                mongo.updateFirst(Query.query(Criteria.where("email").is(email).and(purpose.hash).is(hash)),
                        new Update().unset(purpose.hash).unset(purpose.until), User.class);
                if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
                LOG.warn("Account email delivery failed");
            }
        } catch (RuntimeException failure) {
            LOG.warn("Account email request could not be processed");
        }
    }

    public void reset(String token, String password) {
        Query valid = validToken(Purpose.RESET, token);
        validateNewPassword(password);
        // The token match, consumption, password replacement and revocation epoch change are one write.
        Update change = passwordUpdate(password).set("emailVerifiedAt", Instant.now())
                .unset(Purpose.VERIFY.hash).unset(Purpose.VERIFY.until);
        if (mongo.updateFirst(valid, change, User.class).getModifiedCount() != 1) throw invalidLink();
    }

    public void verify(String token) {
        if (mongo.updateFirst(validToken(Purpose.VERIFY, token), new Update().set("emailVerifiedAt", Instant.now())
                .unset(Purpose.VERIFY.hash).unset(Purpose.VERIFY.until), User.class).getModifiedCount() != 1) throw invalidLink();
    }

    public void change(String id, String current, String password) {
        validateNewPassword(password);
        User user = users.findById(id).orElseThrow(InvalidCredentialsException::new);
        if (!AuthService.canHashPassword(current) || !encoder.matches(current, user.getPasswordHash())) {
            throw new InvalidInputException("Current password is incorrect");
        }
        Query unchanged = Query.query(Criteria.where("_id").is(id).and("passwordHash").is(user.getPasswordHash()));
        if (mongo.updateFirst(unchanged, passwordUpdate(password), User.class).getModifiedCount() != 1) throw new InvalidCredentialsException();
    }

    private Update passwordUpdate(String password) {
        return new Update().set("passwordHash", encoder.encode(password)).set("credentialVersion", UUID.randomUUID().toString())
                .unset(Purpose.RESET.hash).unset(Purpose.RESET.until);
    }

    private void validateNewPassword(String password) {
        if (!AuthService.canHashPassword(password) || password.length() < 8) {
            throw new InvalidInputException("Use at least 8 characters and at most 72 UTF-8 bytes");
        }
    }

    private Query validToken(Purpose purpose, String token) {
        if (token == null || !TOKEN.matcher(token).matches()) throw invalidLink();
        return Query.query(Criteria.where(purpose.hash).is(digest(token)).and(purpose.until).gt(Instant.now()));
    }

    private static InvalidInputException invalidLink() {
        return new InvalidInputException("This link is invalid or has expired");
    }

    static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
    }

    @PreDestroy
    void stopDelivery() {
        delivery.shutdownNow();
    }
}
