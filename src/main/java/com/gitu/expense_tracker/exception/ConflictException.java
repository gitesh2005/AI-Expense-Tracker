package com.gitu.expense_tracker.exception;

public final class ConflictException extends RuntimeException {
    public enum Reason {
        DUPLICATE_ACCOUNT("An account with this email already exists"),
        IDEMPOTENCY_CONFLICT("Idempotency-Key was already used with a different expense"),
        EXPENSE_ALREADY_PROCESSED("This expense was already processed and is no longer in the active ledger");

        private final String message;

        Reason(String message) {
            this.message = message;
        }
    }

    public ConflictException(Reason reason) {
        super(reason.message);
    }
}
