package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.exception.RateLimitExceededException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.function.LongSupplier;

/** Opt-in shared authentication budgets for instances using the same database and signing configuration. */
final class SharedAuthBudget {
    private final MongoTemplate mongo;
    private final SecretKeySpec key;
    private final LongSupplier seconds;

    SharedAuthBudget(MongoTemplate mongo, String secret) {
        this(mongo, secret, () -> Instant.now().getEpochSecond());
    }

    SharedAuthBudget(MongoTemplate mongo, String secret, LongSupplier seconds) {
        this.mongo = mongo;
        this.key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.seconds = seconds;
    }

    void take(String bucket, String identity, int limit) {
        long now = seconds.getAsLong();
        long windowEnd = now - now % 60 + 60;
        String id = digest(bucket + ":" + windowEnd + ":" + identity);
        try {
            // The unique _id turns an upsert against an exhausted bucket into a bounded rejection.
            mongo.upsert(new Query(Criteria.where("_id").is(id).and("count").lt(limit)),
                    new Update().inc("count", 1).setOnInsert("expiresAt", Instant.ofEpochSecond(windowEnd + 60)),
                    Counter.class);
        } catch (DuplicateKeyException duplicate) {
            // First writers can race. Retry as an update only, so races cannot reset a bucket.
            var result = mongo.updateFirst(new Query(Criteria.where("_id").is(id).and("count").lt(limit)),
                    new Update().inc("count", 1), Counter.class);
            if (result.getModifiedCount() == 0) {
                throw new RateLimitExceededException((int) (windowEnd - now));
            }
        }
    }

    private String digest(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(("expense-auth-budget:v1:" + value)
                    .getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot derive an authentication rate bucket", ex);
        }
    }

    @Document("shared_auth_budgets")
    record Counter(@Id String id, long count, @Indexed(expireAfter = "0s") Instant expiresAt) {
    }
}
