package com.gitu.expense_tracker.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.util.matcher.IpAddressMatcher;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

final class ClientPeer {
    private final List<IpAddressMatcher> trusted;

    ClientPeer(String cidrs) {
        trusted = cidrs.isBlank() ? List.of() : Arrays.stream(cidrs.split(",", -1)).map(String::strip)
                .map(cidr -> {
                    String[] parts = cidr.split("/", -1);
                    if (parts.length != 2 || literal(parts[0]) == null || !parts[1].matches("[0-9]{1,3}")
                            || Integer.parseInt(parts[1]) == 0) {
                        throw new IllegalArgumentException("Invalid trusted ingress CIDR");
                    }
                    return new IpAddressMatcher(cidr);
                }).toList();
    }

    String resolve(HttpServletRequest request) {
        String peer = literal(request.getRemoteAddr());
        if (peer == null) return "unknown";
        if (trusted.stream().noneMatch(cidr -> cidr.matches(peer))) return peer;
        var headers = Collections.list(request.getHeaders("CF-Connecting-IP"));
        String client = headers.size() == 1 ? literal(headers.getFirst()) : null;
        return client == null ? peer : client;
    }

    private static String literal(String value) {
        if (value == null || value.length() > 45
                || !(value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")
                || (value.contains(":") && value.matches("[0-9a-fA-F:.]+")))) {
            return null;
        }
        try {
            return InetAddress.getByName(value).getHostAddress();
        } catch (UnknownHostException ignored) {
            return null;
        }
    }
}
