package com.gitu.expense_tracker.security;

public record UserPrincipal(String id, String email, String sessionId) {
}
