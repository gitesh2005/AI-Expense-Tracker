package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.exception.RateLimitExceededException;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

@EnabledIfEnvironmentVariable(named = "AUTHORIZATION_TEST_MONGO_PORT", matches = "[0-9]{1,5}")
class SharedAuthBudgetIntegrationTest {
    @Test
    void twoInstancesShareAnAtomicBudgetAndSeparateIndependentAccounts() throws Exception {
        int port = Integer.parseInt(System.getenv("AUTHORIZATION_TEST_MONGO_PORT"));
        String database = "phase3_auth_budget_" + UUID.randomUUID().toString().replace("-", "");
        try (var client = MongoClients.create("mongodb://127.0.0.1:" + port + "/"
                + database + "?replicaSet=expense-test&directConnection=true")) {
            var mongo = new MongoTemplate(client, database);
            try {
                String key = "local-test-only-auth-budget-key-123";
                var first = new SharedAuthBudget(mongo, key, () -> 127);
                var second = new SharedAuthBudget(mongo, key, () -> 127);
                try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
                    var tasks = IntStream.range(0, 18).mapToObj(index -> pool.submit(() -> {
                        try {
                            (index % 2 == 0 ? first : second).take("login-account", "synthetic-a", 5);
                            return 1;
                        } catch (RateLimitExceededException ignored) {
                            return 0;
                        }
                    })).toList();
                    int accepted = 0;
                    for (var task : tasks) accepted += task.get(12, TimeUnit.SECONDS);
                    assertEquals(5, accepted);
                }
                assertThrows(RateLimitExceededException.class,
                        () -> second.take("login-account", "synthetic-a", 5));
                second.take("login-account", "synthetic-b", 5);
            } finally {
                if (database.equals(mongo.getDb().getName())) mongo.getDb().drop();
            }
        }
    }
}
