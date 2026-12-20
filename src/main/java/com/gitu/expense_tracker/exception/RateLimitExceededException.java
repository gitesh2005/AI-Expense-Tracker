package com.gitu.expense_tracker.exception;

public final class RateLimitExceededException extends RuntimeException {
    public static final String MESSAGE = "Too many requests. Please wait before trying again.";
    private final int retryAfterSeconds;

    public RateLimitExceededException(int retryAfterSeconds) {
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public int retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
