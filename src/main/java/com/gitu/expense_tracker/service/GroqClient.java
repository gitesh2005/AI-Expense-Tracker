package com.gitu.expense_tracker.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
class GroqClient {
    private static final URI APPROVED_ENDPOINT = URI.create("https://api.groq.com/openai/v1/chat/completions");
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final int MAX_REQUEST_BYTES = 7 * 1024 * 1024;
    private static final Duration DEADLINE = Duration.ofSeconds(25);

    private final String credential;
    private final URI endpoint;
    private final ObjectMapper json;
    private final HttpClient http;

    @Autowired
    GroqClient(@Value("${groq.api.url:}") String destination, @Value("${groq.api.key:}") String credential,
               ObjectMapper json) {
        this(destination, credential, json, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build());
    }

    GroqClient(String destination, String credential, ObjectMapper json, HttpClient http) {
        this.endpoint = credential.isBlank() || destination.isBlank() ? null : approvedEndpoint(destination);
        this.credential = credential;
        this.json = json;
        this.http = http;
    }

    boolean enabled() {
        return endpoint != null;
    }

    String complete(String model, String instruction, Object input, int maxTokens, boolean jsonOutput) {
        if (!enabled()) {
            throw new Unavailable();
        }

        var payload = new LinkedHashMap<String, Object>();
        payload.put("model", model);
        payload.put("messages", List.of(Map.of("role", "system", "content", instruction),
                Map.of("role", "user", "content", input)));
        payload.put("max_completion_tokens", maxTokens);
        if (jsonOutput) {
            payload.put("response_format", Map.of("type", "json_object"));
        }
        byte[] bytes = json.writeValueAsBytes(payload);
        if (bytes.length > MAX_REQUEST_BYTES) {
            throw new InvalidOutput();
        }
        HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(DEADLINE)
                .header("Authorization", "Bearer " + credential)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build();
        var pending = http.sendAsync(request, ignored -> new BoundedResponse());
        try {
            HttpResponse<byte[]> response = pending.get(DEADLINE.toMillis(), TimeUnit.MILLISECONDS);
            if (response.statusCode() != 200) {
                throw new Unavailable();
            }
            return readCompletion(response.body());
        } catch (InterruptedException exception) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new Unavailable();
        } catch (TimeoutException exception) {
            pending.cancel(true);
            throw new Unavailable();
        } catch (ExecutionException exception) {
            throw new Unavailable();
        }
    }

    String readCompletion(byte[] bytes) {
        if (bytes.length == 0 || bytes.length > MAX_RESPONSE_BYTES) {
            throw new InvalidOutput();
        }
        try {
            JsonNode choices = json.readTree(bytes).path("choices");
            if (!choices.isArray() || choices.size() != 1) {
                throw new InvalidOutput();
            }
            JsonNode choice = choices.path(0);
            JsonNode message = choice.path("message");
            JsonNode content = message.path("content");
            if (!"stop".equals(choice.path("finish_reason").asText())
                    || !"assistant".equals(message.path("role").asText())
                    || message.hasNonNull("tool_calls") || message.hasNonNull("function_call")
                    || !content.isString() || content.asText().isBlank() || content.asText().length() > 4096) {
                throw new InvalidOutput();
            }
            return content.asText().strip();
        } catch (JacksonException exception) {
            throw new InvalidOutput();
        }
    }

    static URI approvedEndpoint(String destination) {
        try {
            if (APPROVED_ENDPOINT.equals(URI.create(destination.strip()))) {
                return APPROVED_ENDPOINT;
            }
        } catch (IllegalArgumentException ignored) {
            // Avoid including potentially sensitive configuration in the startup error.
        }
        throw new IllegalArgumentException("GROQ_API_URL must be the approved Groq chat completions HTTPS endpoint");
    }

    static final class Unavailable extends RuntimeException {
    }

    static final class InvalidOutput extends RuntimeException {
    }

    static final class BoundedResponse implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> output = HttpResponse.BodySubscribers.ofByteArray();
        private Flow.Subscription subscription;
        private long bytes;

        @Override
        public java.util.concurrent.CompletionStage<byte[]> getBody() {
            return output.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            output.onSubscribe(subscription);
        }

        @Override
        public void onNext(List<ByteBuffer> data) {
            for (ByteBuffer buffer : data) {
                bytes += buffer.remaining();
                if (bytes > MAX_RESPONSE_BYTES) {
                    subscription.cancel();
                    output.onError(new IOException("Provider response exceeds the byte limit"));
                    return;
                }
            }
            output.onNext(data);
        }

        @Override
        public void onError(Throwable error) {
            output.onError(error);
        }

        @Override
        public void onComplete() {
            output.onComplete();
        }
    }
}
