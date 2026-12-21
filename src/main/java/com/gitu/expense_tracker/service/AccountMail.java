package com.gitu.expense_tracker.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
final class AccountMail {
    private static final URI ENDPOINT = URI.create("https://api.brevo.com/v3/smtp/email");
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4)).build();
    private final String key;
    private final String sender;
    private final URI origin;

    AccountMail(ObjectMapper json, @Value("${ACCOUNT_MAIL_API_KEY:}") String key,
                @Value("${ACCOUNT_MAIL_FROM:}") String sender, @Value("${ACCOUNT_MAIL_ORIGIN:}") String origin) {
        this.json = json;
        this.key = key;
        this.sender = sender;
        if (key.isBlank() && sender.isBlank() && origin.isBlank()) {
            this.origin = null;
        } else {
            URI configured = URI.create(origin);
            if (key.isBlank() || sender.isBlank() || !"https".equals(configured.getScheme()) || configured.getHost() == null
                    || configured.getUserInfo() != null || !configured.getPath().isEmpty() || configured.getQuery() != null
                    || configured.getFragment() != null) throw new IllegalArgumentException("Invalid account mail configuration");
            this.origin = configured;
        }
    }

    boolean enabled() {
        return origin != null;
    }

    void send(String recipient, AccountSecurityService.Purpose purpose, String token) throws IOException, InterruptedException {
        boolean reset = purpose == AccountSecurityService.Purpose.RESET;
        String title = reset ? "Reset your Expense Tracker password" : "Verify your Expense Tracker email";
        String link = origin + "/#" + (reset ? "reset-password=" : "verify-email=") + token;
        String body = json.writeValueAsString(Map.of("sender", Map.of("email", sender), "to", List.of(Map.of("email", recipient)),
                "subject", title, "textContent", title + ":\n" + link + "\n\nIf you did not request this, you can ignore this email."));
        // Keep credentials and token-bearing URLs out of error messages and never follow redirects.
        var request = HttpRequest.newBuilder(ENDPOINT).timeout(Duration.ofSeconds(10)).header("api-key", key)
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
        int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        if (status < 200 || status >= 300) throw new IOException("Transactional email was rejected");
    }
}
