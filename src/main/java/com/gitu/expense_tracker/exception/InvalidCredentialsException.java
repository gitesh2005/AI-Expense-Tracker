package com.gitu.expense_tracker.exception;

public class InvalidCredentialsException extends RuntimeException {
    static final String MESSAGE = "Invalid email or password";

    public InvalidCredentialsException() {
        super(MESSAGE);
    }
}
