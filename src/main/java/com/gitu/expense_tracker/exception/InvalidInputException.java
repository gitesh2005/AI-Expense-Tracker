package com.gitu.expense_tracker.exception;

/** A client validation error whose message is written by the application. */
public class InvalidInputException extends IllegalArgumentException {
    public InvalidInputException(String message) {
        super(message);
    }
}
