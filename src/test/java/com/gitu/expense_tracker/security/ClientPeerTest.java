package com.gitu.expense_tracker.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ClientPeerTest {
    @Test
    void trustsOneLiteralOnlyFromAnExplicitIngressNetwork() {
        var resolver = new ClientPeer("192.0.2.0/24");
        var direct = new MockHttpServletRequest();
        direct.setRemoteAddr("198.51.100.1");
        direct.addHeader("CF-Connecting-IP", "203.0.113.1");
        assertEquals("198.51.100.1", resolver.resolve(direct));

        var ingress = new MockHttpServletRequest();
        ingress.setRemoteAddr("192.0.2.20");
        ingress.addHeader("X-Forwarded-For", "192.0.2.1");
        ingress.addHeader("CF-Connecting-IP", "203.0.113.1");
        assertEquals("203.0.113.1", resolver.resolve(ingress));
        ingress.addHeader("CF-Connecting-IP", "203.0.113.2");
        assertEquals("192.0.2.20", resolver.resolve(ingress));
        assertThrows(IllegalArgumentException.class, () -> new ClientPeer("0.0.0.0/0"));
    }
}
