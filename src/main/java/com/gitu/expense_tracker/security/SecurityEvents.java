package com.gitu.expense_tracker.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;

public enum SecurityEvents {
    AUTHENTICATION_REQUIRED,
    LOGIN_FAILED,
    INVALID_BEARER,
    ACCESS_DENIED,
    RESOURCE_UNAVAILABLE,
    RATE_LIMITED,
    INPUT_REJECTED,
    AI_PROCESSING_FAILED,
    DATABASE_UNAVAILABLE,
    REQUEST_FAILED;

    private static final Logger LOGGER = LoggerFactory.getLogger(SecurityEvents.class);
    private static final long INTERVAL = Duration.ofSeconds(1).toNanos();

    private long lastEmission = Long.MIN_VALUE;
    private long suppressed;

    public void record() {
        long omitted = nextEvent(System.nanoTime());
        if (omitted >= 0) {
            LOGGER.atWarn()
                    .addKeyValue("event", name())
                    .addKeyValue("suppressed", omitted)
                    .log("Security event");
        }
    }

    private synchronized long nextEvent(long now) {
        if (lastEmission != Long.MIN_VALUE && now - lastEmission < INTERVAL) {
            suppressed++;
            return -1;
        }
        lastEmission = now;
        long omitted = suppressed;
        suppressed = 0;
        return omitted;
    }
}
