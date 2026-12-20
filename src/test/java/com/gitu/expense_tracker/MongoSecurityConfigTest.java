package com.gitu.expense_tracker;

import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.MongoCredential;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.mongodb.autoconfigure.MongoAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MongoSecurityConfigTest {

    private final MongoSecurityConfig config = new MongoSecurityConfig();

    @Test
    void permitsLoopbackDevelopmentAndAuthenticatedTlsSettings() {
        assertDoesNotThrow(() -> check(settings("mongodb://127.0.0.1:27017/test")));
        MongoClientSettings.Builder secure = withCredential(settings("mongodb://db.example.invalid/test?tls=true"));
        assertDoesNotThrow(() -> check(secure));
    }

    @Test
    void remoteDatabaseRequiresBothAuthenticationAndTls() {
        assertThrows(IllegalStateException.class,
                () -> check(withCredential(settings("mongodb://db.example.invalid/test"))));
        assertThrows(IllegalStateException.class, () -> check(settings("mongodb://db.example.invalid/test?tls=true")));
        assertThrows(IllegalStateException.class, () -> check(settings("mongodb://localhost,db.example.invalid/test")));
    }

    @Test
    void rejectsDisabledHostnameVerification() {
        MongoClientSettings.Builder unsafe = withCredential(
                settings("mongodb://db.example.invalid/test?tls=true&tlsAllowInvalidHostnames=true"));
        assertThrows(IllegalStateException.class, () -> check(unsafe));
    }

    @Test
    void bootValidatesEffectiveConfigurationBeforeCreatingRemoteClient() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(MongoAutoConfiguration.class))
                .withUserConfiguration(MongoSecurityConfig.class)
                .withPropertyValues("spring.mongodb.uri=mongodb://db.example.invalid/test")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasRootCauseMessage("Remote MongoDB requires TLS and database authentication"));
    }

    @Test
    void invalidDriverOptionsFailStartupWithASafeRootCause() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(MongoAutoConfiguration.class))
                .withUserConfiguration(MongoSecurityConfig.class)
                .withPropertyValues("spring.mongodb.uri=mongodb://127.0.0.1:1/test?connectTimeoutMS=fixture-marker")
                .run(context -> assertThat(context).hasFailed()
                        .getFailure().hasRootCauseMessage("MongoDB connection configuration is invalid"));
    }

    private void check(MongoClientSettings.Builder builder) {
        config.verifyMongoConnectionSecurity().customize(builder);
    }

    private MongoClientSettings.Builder settings(String uri) {
        return MongoClientSettings.builder().applyConnectionString(new ConnectionString(uri));
    }

    private MongoClientSettings.Builder withCredential(MongoClientSettings.Builder builder) {
        return builder.credential(MongoCredential.createCredential("fixture", "test", new char[] {'x'}));
    }
}
