package com.gitu.expense_tracker.security;

import com.gitu.expense_tracker.exception.RateLimitExceededException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ApiRateLimitsTest {
    private final AtomicLong ticks = new AtomicLong();
    private final ApiRateLimits limits = new ApiRateLimits(ticks::get);

    @Test
    void accountQuotaExpiresWithoutExtendingDuringDenials() {
        for (int request = 0; request < 5; request++) {
            limits.loginAccount("first@example.test");
        }
        assertEquals(60, assertThrows(RateLimitExceededException.class,
                () -> limits.loginAccount("first@example.test")).retryAfterSeconds());
        ticks.set(Duration.ofMillis(59_500).toNanos());
        assertEquals(1, assertThrows(RateLimitExceededException.class,
                () -> limits.loginAccount("first@example.test")).retryAfterSeconds());
        limits.loginAccount("second@example.test");
        ticks.set(Duration.ofMinutes(1).toNanos());
        assertDoesNotThrow(() -> limits.loginAccount("first@example.test"));
    }

    @Test
    void keyCapacityNeverEvictsAnActiveIdentityToAdmitAnother() {
        var window = new ApiRateLimits.Window(1, 2, ticks::get);
        window.take("first");
        ticks.set(Duration.ofSeconds(20).toNanos());
        window.take("second");
        assertEquals(40, assertThrows(RateLimitExceededException.class,
                () -> window.take("third")).retryAfterSeconds());
        assertThrows(RateLimitExceededException.class, () -> window.take("first"));
        ticks.set(Duration.ofMinutes(1).toNanos());
        window.take("third");
        assertThrows(RateLimitExceededException.class, () -> window.take("second"));
    }

    @Test
    void sharedRegistrationQuotaCoversMultiplePeers() {
        for (int request = 0; request < 30; request++) {
            limits.registrationPeer("peer-" + request);
        }
        assertEquals(60, assertThrows(RateLimitExceededException.class,
                () -> limits.registrationPeer("another-peer")).retryAfterSeconds());
        ticks.set(Duration.ofMinutes(1).toNanos());
        limits.registrationPeer("another-peer");
    }

    @Test
    void aiPermitIsReleasedOnFailureAndBusyRequestsAreRejected() {
        var occupied = new ArrayList<ApiRateLimits.Permit>();
        try {
            for (int index = 0; index < 3; index++) {
                occupied.add(limits.ai("account-" + index));
            }
            assertThrows(IllegalStateException.class, () -> {
                try (var permit = limits.ai("fourth")) {
                    assertEquals(2, assertThrows(RateLimitExceededException.class,
                            () -> limits.ai("fifth")).retryAfterSeconds());
                    throw new IllegalStateException("Synthetic handler failure");
                }
            });
            try (var permit = limits.ai("fifth")) {
                assertEquals(2, assertThrows(RateLimitExceededException.class,
                        () -> limits.ai("sixth")).retryAfterSeconds());
            }
        } finally {
            occupied.forEach(ApiRateLimits.Permit::close);
        }
    }

    @Test
    void authenticatedAndBulkQuotasRecoverWithoutSharingAccountBuckets() {
        for (int request = 0; request < 100; request++) {
            limits.authenticated("first");
        }
        assertEquals(60, assertThrows(RateLimitExceededException.class,
                () -> limits.authenticated("first")).retryAfterSeconds());
        limits.authenticated("second");
        for (int request = 0; request < 3; request++) {
            try (var permit = limits.bulk("first")) {
                // Complete each operation before starting the next one.
            }
        }
        assertEquals(60, assertThrows(RateLimitExceededException.class,
                () -> limits.bulk("first")).retryAfterSeconds());
        try (var second = limits.bulk("second"); var third = limits.bulk("third")) {
            assertEquals(2, assertThrows(RateLimitExceededException.class,
                    () -> limits.bulk("fourth")).retryAfterSeconds());
        }
        ticks.set(Duration.ofMinutes(1).toNanos());
        limits.authenticated("first");
        try (var permit = limits.bulk("first")) {
            // The original account can now run another bulk operation.
        }
    }
}
