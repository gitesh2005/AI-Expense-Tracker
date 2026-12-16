package com.gitu.expense_tracker;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ApiCorsConfigurationTest {
    @Test
    void permitsViteByDefaultLocallyAndOnlyTheDeployedFrontendOnRender() {
        String deployed = "https://ai-expense-tracker-frontend.netlify.app";
        assertEquals(List.of(deployed, "http://localhost:5173"), AppConfig.browserOrigins("", false));
        assertEquals(List.of(deployed), AppConfig.browserOrigins("", true));
    }

    @Test
    void normalizesExplicitOriginsWithoutExpandingTheAllowlist() {
        assertEquals(List.of("https://sample.example", "http://[::1]:5173"),
                AppConfig.browserOrigins("https://SAMPLE.example:443, https://sample.example, http://[::1]:5173", true));
    }

    @Test
    void rejectsWildcardsNonLoopbackHttpAndInvalidOriginComponents() {
        for (String origin : List.of("*", "null", "https://*.example.test", "https://example.test/path",
                "https://example.test/", "https://example.test?query", "https://example.test#fragment",
                "https://user@example.test", "http://example.test", "https://example.test:65536",
                "https://example.test:", "https://example.test,")) {
            assertThrows(IllegalArgumentException.class, () -> AppConfig.browserOrigins(origin, true), origin);
        }
    }
}
