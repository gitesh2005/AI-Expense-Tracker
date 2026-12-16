package com.gitu.expense_tracker;

import com.mongodb.ReadConcern;
import com.mongodb.TransactionOptions;
import com.mongodb.WriteConcern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.data.mongodb.MongoDatabaseFactory;
import org.springframework.data.mongodb.MongoTransactionManager;
import org.springframework.web.client.RestTemplate;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Configuration
public class AppConfig {

    private static final String FRONTEND_ORIGIN = "https://ai-expense-tracker-frontend.netlify.app";
    private static final String VITE_ORIGIN = "http://localhost:5173";
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]");

    @Bean
    MongoTransactionManager mongoTransactionManager(MongoDatabaseFactory database) {
        return new MongoTransactionManager(database, TransactionOptions.builder()
                .readConcern(ReadConcern.SNAPSHOT)
                .writeConcern(WriteConcern.MAJORITY)
                .build());
    }

    @Bean
    public RestTemplate restTemplate() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(30000);
        return new RestTemplate(factory);
    }

    @Bean
    UrlBasedCorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins:}") String configuredOrigins,
            @Value("${RENDER:false}") boolean renderHosted) {
        CorsConfiguration cors = new CorsConfiguration();
        cors.setAllowedOrigins(browserOrigins(configuredOrigins, renderHosted));
        cors.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "DELETE", "OPTIONS"));
        cors.setAllowedHeaders(List.of(HttpHeaders.ACCEPT, HttpHeaders.AUTHORIZATION,
                HttpHeaders.CONTENT_TYPE, "Idempotency-Key"));
        cors.setExposedHeaders(List.of(HttpHeaders.RETRY_AFTER, HttpHeaders.CONTENT_DISPOSITION));
        cors.setAllowCredentials(false);
        cors.setMaxAge(600L);

        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cors);
        return source;
    }

    static List<String> browserOrigins(String origins, boolean renderHosted) {
        if (origins.isBlank()) {
            return renderHosted ? List.of(FRONTEND_ORIGIN) : List.of(FRONTEND_ORIGIN, VITE_ORIGIN);
        }
        return Arrays.stream(origins.split(",", -1)).map(String::trim).map(AppConfig::parseOrigin).distinct().toList();
    }

    private static String parseOrigin(String value) {
        final URI origin;
        try {
            origin = URI.create(value);
        } catch (IllegalArgumentException ignored) {
            throw invalidOrigin();
        }
        if (origin.getScheme() == null || origin.getHost() == null || origin.getRawUserInfo() != null
                || origin.getRawPath() == null || !origin.getRawPath().isEmpty()
                || origin.getRawQuery() != null || origin.getRawFragment() != null) {
            throw invalidOrigin();
        }

        String scheme = origin.getScheme().toLowerCase(Locale.ROOT);
        String host = origin.getHost().toLowerCase(Locale.ROOT);
        int port = origin.getPort();
        boolean https = "https".equals(scheme);
        if ((!https && !("http".equals(scheme) && LOOPBACK.contains(host)))
                || port == 0 || port > 65535
                || !origin.getRawAuthority().equalsIgnoreCase(host + (port < 0 ? "" : ":" + port))) {
            throw invalidOrigin();
        }
        int defaultPort = https ? 443 : 80;
        return scheme + "://" + host + (port < 0 || port == defaultPort ? "" : ":" + port);
    }

    private static IllegalArgumentException invalidOrigin() {
        return new IllegalArgumentException("CORS_ALLOWED_ORIGINS must contain exact HTTPS origins or loopback HTTP origins");
    }
}
