package com.gitu.expense_tracker;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.mongodb.autoconfigure.MongoClientSettingsBuilderCustomizer;
import org.springframework.boot.mongodb.autoconfigure.MongoProperties;
import org.springframework.boot.mongodb.autoconfigure.PropertiesMongoConnectionDetails;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

import java.util.Set;

@Configuration(proxyBeanMethods = false)
class MongoSecurityConfig {

    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]");

    @Bean
    PropertiesMongoConnectionDetails safeMongoConnectionDetails(MongoProperties properties,
                                                                 ObjectProvider<SslBundles> sslBundles) {
        return new PropertiesMongoConnectionDetails(properties, sslBundles.getIfAvailable()) {
            @Override
            public ConnectionString getConnectionString() {
                try {
                    return super.getConnectionString();
                } catch (IllegalArgumentException ignored) {
                    // Driver parse exceptions can include fragments of the configured URI.
                    throw new IllegalStateException("MongoDB connection configuration is invalid");
                }
            }
        };
    }

    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    MongoClientSettingsBuilderCustomizer verifyMongoConnectionSecurity() {
        return builder -> {
            MongoClientSettings settings = builder.build();
            var cluster = settings.getClusterSettings();
            boolean loopback = cluster.getSrvHost() == null
                    && cluster.getHosts().stream().allMatch(address -> LOOPBACK_HOSTS.contains(address.getHost()));

            if (settings.getSslSettings().isInvalidHostNameAllowed()) {
                throw new IllegalStateException("MongoDB TLS hostname verification must stay enabled");
            }
            if (!loopback && (!settings.getSslSettings().isEnabled() || settings.getCredential() == null)) {
                throw new IllegalStateException("Remote MongoDB requires TLS and database authentication");
            }
        };
    }
}
