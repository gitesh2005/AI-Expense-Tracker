package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.exception.InvalidCredentialsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class BrowserSessions {
    private static final Duration IDLE = Duration.ofMinutes(30);
    private static final Duration MAX_AGE = Duration.ofDays(7);
    private static final Duration TOUCH_INTERVAL = Duration.ofMinutes(1);
    private static final Pattern ID = Pattern.compile("[a-f0-9]{32}");
    private static final Pattern CREDENTIAL = Pattern.compile("[0-9]{1,10}\\.[A-Za-z0-9_-]{43}");
    private final MongoTemplate mongo;
    private final SecretKeySpec key;

    public BrowserSessions(MongoTemplate mongo, @Value("${security.jwt.secret:}") String secret) {
        this.mongo = mongo;
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }

    public static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    public Issued open(String owner) {
        return open(owner, null);
    }

    public Issued open(String owner, String credentialVersion) {
        Instant now = Instant.now();
        Entry entry = new Entry(UUID.randomUUID().toString().replace("-", ""), owner, 0,
                now.plus(IDLE), now.plus(MAX_AGE), false, null, null, credentialVersion);
        mongo.insert(entry);
        return issued(entry, now);
    }

    public Issued renew(String id, String credential, String attempt) {
        if (!validId(attempt)) throw new InvalidCredentialsException();
        long version = validate(id, credential);
        Instant now = Instant.now();
        Entry entry = mongo.findAndModify(new Query(active(id, now).and("version").is(version)
                        .and("lastAttempt").ne(attempt)),
                new Update().inc("version", 1).set("idleUntil", now.plus(IDLE))
                        .set("lastAttempt", attempt).set("renewedAt", now),
                FindAndModifyOptions.options().returnNew(true), Entry.class);
        if (entry == null) {
            // Recover a lost response without accepting a refresh replay with a different attempt.
            entry = mongo.findOne(new Query(active(id, now).and("version").in(version, version + 1)
                    .and("lastAttempt").is(attempt).and("renewedAt").gt(now.minusSeconds(30))), Entry.class);
        }
        if (entry == null) {
            // A valid older credential is a replay. The version check and rotation are atomic.
            mongo.updateFirst(new Query(active(id, now).and("version").gt(version)),
                    new Update().set("revoked", true), Entry.class);
            throw new InvalidCredentialsException();
        }
        return issued(entry, now);
    }

    public void revoke(String id, String credential) {
        long version = validate(id, credential);
        mongo.updateFirst(new Query(Criteria.where("_id").is(id).and("version").gte(version)),
                new Update().set("revoked", true), Entry.class);
    }

    public void revokeForOwner(String id, String owner) {
        if (!validId(id)) return;
        mongo.updateFirst(new Query(Criteria.where("_id").is(id).and("owner").is(owner)),
                new Update().set("revoked", true), Entry.class);
    }

    public boolean authorize(String id, String owner) {
        Instant now = Instant.now();
        if (!validId(id)) return false;
        Entry entry = mongo.findOne(new Query(active(id, now).and("owner").is(owner)), Entry.class);
        if (entry == null) return false;
        if (entry.idleUntil().isBefore(now.plus(IDLE).minus(TOUCH_INTERVAL))) {
            // Keep both predicates in the BSON query. Spring Data does not merge repeated field criteria.
            var unchanged = new Criteria().andOperator(active(id, now), Criteria.where("idleUntil").is(entry.idleUntil()));
            mongo.updateFirst(new Query(unchanged),
                    new Update().set("idleUntil", now.plus(IDLE)), Entry.class);
        }
        return true;
    }

    private Criteria active(String id, Instant now) {
        return Criteria.where("_id").is(id).and("revoked").is(false)
                .and("idleUntil").gt(now).and("absoluteUntil").gt(now);
    }

    private long validate(String id, String credential) {
        if (!validId(id) || credential == null || !CREDENTIAL.matcher(credential).matches()) {
            throw new InvalidCredentialsException();
        }
        long version = Long.parseLong(credential.substring(0, credential.indexOf('.')));
        if (!MessageDigest.isEqual(credential.getBytes(StandardCharsets.US_ASCII),
                credential(id, version).getBytes(StandardCharsets.US_ASCII))) {
            throw new InvalidCredentialsException();
        }
        return version;
    }

    private Issued issued(Entry entry, Instant now) {
        return new Issued(entry.id(), entry.owner(), credential(entry.id(), entry.version()),
                Duration.between(now, entry.absoluteUntil()), entry.credentialVersion());
    }

    private String credential(String id, long version) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            byte[] tag = mac.doFinal(("expense-browser-refresh:v1:" + id + ":" + version)
                    .getBytes(StandardCharsets.US_ASCII));
            return version + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(tag);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot sign session credentials", ex);
        }
    }

    public record Issued(String id, String owner, String credential, Duration remaining, String credentialVersion) {
        public Issued(String id, String owner, String credential, Duration remaining) {
            this(id, owner, credential, remaining, null);
        }
        @Override
        public String toString() {
            return "Browser session issuance";
        }
    }

    @Document("browser_sessions")
    record Entry(@Id String id, String owner, long version, Instant idleUntil,
                 @Indexed(expireAfter = "0s") Instant absoluteUntil, boolean revoked,
                 String lastAttempt, Instant renewedAt, String credentialVersion) {
    }
}
