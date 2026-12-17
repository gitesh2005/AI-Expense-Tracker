package com.gitu.expense_tracker;

import org.springframework.test.context.TestPropertySource;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Keep full Spring test contexts independent of runtime credentials and production services. */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@TestPropertySource(properties = {
        "spring.mongodb.uri=mongodb://127.0.0.1:1/isolated_security_test?serverSelectionTimeoutMS=500",
        "spring.mongodb.database=isolated_security_test",
        "spring.data.mongodb.auto-index-creation=false",
        "security.jwt.secret=" + IsolatedSecurityTest.JWT_FIXTURE,
        "security.jwt.expiration=3600",
        "groq.api.key=",
        "groq.api.url="
})
public @interface IsolatedSecurityTest {
    // Exactly 32 UTF-8 bytes, so the test server consistently uses HS256.
    String JWT_FIXTURE = "phase14-test-signing-fixture-123";
}
