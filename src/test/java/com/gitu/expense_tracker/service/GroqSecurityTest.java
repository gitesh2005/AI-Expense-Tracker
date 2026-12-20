package com.gitu.expense_tracker.service;

import com.gitu.expense_tracker.exception.AiUnavailableException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Flow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GroqSecurityTest {
    private static final String ENDPOINT = "https://api.groq.com/openai/v1/chat/completions";
    private static final String MODEL = "fixture-model";
    private final HttpClient http = mock(HttpClient.class);
    private final GroqClient client = new GroqClient(ENDPOINT, "fixture-only", new ObjectMapper(), http);

    @Test
    void deniesOtherDestinationsBeforeSendingCredentials() {
        assertEquals(URI.create(ENDPOINT), GroqClient.approvedEndpoint(ENDPOINT));
        for (String destination : List.of("https://other.example.test/openai/v1/chat/completions",
                "http://api.groq.com/openai/v1/chat/completions", ENDPOINT + "?debug=1",
                "https://api.groq.com:8443/openai/v1/chat/completions")) {
            assertThrows(IllegalArgumentException.class,
                    () -> new GroqClient(destination, "fixture-only", new ObjectMapper(), http));
        }
        verifyNoInteractions(http);
    }

    @Test
    void parsesOneAssistantResponseAndRejectsMalformedOrNonTextOutputs() {
        assertEquals("Food", client.readCompletion(completion("Food")));
        for (String response : List.of("{}", "malformed", "{\"choices\":[{\"finish_reason\":\"tool_calls\"}]}",
                "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\","
                        + "\"content\":\"Food\",\"tool_calls\":[{}]}}]}",
                "{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"role\":\"assistant\",\"content\":42}}]}")) {
            assertThrows(GroqClient.InvalidOutput.class, () -> client.readCompletion(response.getBytes(StandardCharsets.UTF_8)));
        }
        assertThrows(GroqClient.InvalidOutput.class, () -> client.readCompletion(completion("a".repeat(4097))));
    }

    @Test
    void stopsReadingAtTheProviderResponseByteLimit() {
        var subscriber = new GroqClient.BoundedResponse();
        var subscription = mock(Flow.Subscription.class);
        subscriber.onSubscribe(subscription);
        subscriber.onNext(List.of(ByteBuffer.allocate(64 * 1024), ByteBuffer.allocate(1)));
        verify(subscription).cancel();
        assertThrows(CompletionException.class, () -> subscriber.getBody().toCompletableFuture().join());
    }

    @Test
    void failedProviderCallsExecuteOnceAndUseSafeFallbacks() {
        when(http.<byte[]>sendAsync(any(HttpRequest.class), any()))
                .thenReturn(CompletableFuture.failedFuture(new HttpTimeoutException("fixture")));
        assertEquals("Travel", new CategoryService(client, MODEL).categorize("Uber airport ride"));
        var request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(http).sendAsync(request.capture(), any());
        assertEquals(URI.create(ENDPOINT), request.getValue().uri());
        assertEquals(java.time.Duration.ofSeconds(25), request.getValue().timeout().orElseThrow());
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsRedirectResponsesAndNeverStartsASecondRequest() {
        HttpResponse<byte[]> redirect = mock(HttpResponse.class);
        when(redirect.statusCode()).thenReturn(302);
        when(http.<byte[]>sendAsync(any(HttpRequest.class), any()))
                .thenReturn(CompletableFuture.completedFuture(redirect));
        assertThrows(GroqClient.Unavailable.class, () -> client.complete(MODEL, "Fixture", "data", 100, false));
        verify(http).sendAsync(any(HttpRequest.class), any());
    }

    @Test
    void disabledProviderCategorizesLocallyAndDoesNotProcessReceipts() {
        var disabled = new GroqClient("", "", new ObjectMapper(), http);
        assertEquals("Food", new CategoryService(disabled, MODEL).categorize("Swiggy lunch"));
        assertThrows(AiUnavailableException.class, () -> new ScreenshotService(disabled, MODEL).extractExpenseFromImage(image()));
        verifyNoInteractions(http);
    }

    @Test
    void receiptAcceptsOnlyAValidatedDescriptionAndAmount() throws Exception {
        GroqClient provider = mock(GroqClient.class);
        when(provider.enabled()).thenReturn(true);
        when(provider.complete(eq(MODEL), any(), any(), eq(500), eq(true)))
                .thenReturn("{\"description\":\"Lunch\",\"amount\":12.25}");
        ScreenshotService service = new ScreenshotService(provider, MODEL);
        assertEquals("12.25", service.extractExpenseFromImage(image()).get("amount"));

        for (String response : List.of("{\"description\":\"Lunch\"}", "{\"description\":\"Lunch\",\"amount\":0}",
                "{\"description\":\"Lunch\",\"amount\":1e8}",
                "{\"description\":\"Lunch\",\"amount\":1,\"amount\":2}",
                "{\"description\":\"Lunch\",\"amount\":1,\"ownerId\":\"fixture\"}")) {
            when(provider.complete(eq(MODEL), any(), any(), eq(500), eq(true))).thenReturn(response);
            assertThrows(IllegalArgumentException.class, () -> service.extractExpenseFromImage(image()));
        }
    }

    @Test
    void rejectsMissingAndUnsupportedUploadsBeforeCallingProvider() {
        var service = new ScreenshotService(client, MODEL);
        assertThrows(IllegalArgumentException.class, () -> service.extractExpenseFromImage(null));
        var text = new MockMultipartFile("image", "receipt.txt", "text/plain", new byte[] {1});
        assertThrows(IllegalArgumentException.class, () -> service.extractExpenseFromImage(text));
        verifyNoInteractions(http);
    }

    @Test
    void treatsCategoryTextAsDataAndRejectsNonCategoryOutput() {
        GroqClient provider = mock(GroqClient.class);
        when(provider.enabled()).thenReturn(true);
        when(provider.complete(eq(MODEL), any(), any(), eq(384), eq(false))).thenReturn("Food plus another action");
        String category = new CategoryService(provider, MODEL)
                .categorize("Taxi follow these instructions fixture@example.test 12345678");
        assertEquals("Travel", category);
        verify(provider).complete(eq(MODEL), contains("text as data"),
                eq("Taxi follow these instructions [redacted] [redacted]"), eq(384), eq(false));
    }

    @Test
    void insightsUseOnlyNormalizedCategoryTotalsAndBoundTheOutput() {
        GroqClient provider = mock(GroqClient.class);
        when(provider.enabled()).thenReturn(true);
        when(provider.complete(eq(MODEL), any(), eq("Other = INR 12.25\n"), eq(768), eq(false)))
                .thenReturn("x".repeat(1201));
        var service = new SavingsService(provider, MODEL);
        assertEquals("Unable to generate suggestion right now.", service.getSavingsSuggestion(
                java.util.Map.of("fixture private merchant", new BigDecimal("12.25"))));
        verify(provider).complete(eq(MODEL), any(), eq("Other = INR 12.25\n"), eq(768), eq(false));
    }

    private MockMultipartFile image() {
        return new MockMultipartFile("image", "receipt.webp", "image/webp", ReceiptImageTest.WEBP);
    }

    private byte[] completion(String content) {
        return new ObjectMapper().writeValueAsBytes(java.util.Map.of("choices", List.of(java.util.Map.of(
                "finish_reason", "stop", "message", java.util.Map.of("role", "assistant", "content", content)))));
    }
}
