package com.virtue.people.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

@Component
public class SourceAddress {

    private static final Map<String, List<String>> RANGES = Map.of(
            "loopback", List.of("127.0.0.0/8", "::1/128"),
            "linklocal", List.of("169.254.0.0/16", "fe80::/10"),
            "uniquelocal", List.of("10.0.0.0/8", "172.16.0.0/12", "192.168.0.0/16", "fc00::/7"));

    private final List<IpAddressMatcher> trusted;

    public SourceAddress(@Value("${virtue.public.trusted-proxies}") String proxies) {
        this.trusted = Arrays.stream(proxies.split(","))
                .map(String::strip)
                .filter(p -> !p.isEmpty())
                .flatMap(p -> RANGES.getOrDefault(p, List.of(p)).stream())
                .map(IpAddressMatcher::new)
                .toList();
    }

    public String of(HttpServletRequest request) {
        List<String> forwarded = Collections.list(request.getHeaders("X-Forwarded-For")).stream()
                .flatMap(h -> Arrays.stream(h.split(",")))
                .map(String::strip)
                .filter(a -> !a.isEmpty())
                .toList()
                .reversed();
        String source = request.getRemoteAddr();
        for (String next : forwarded) {
            if (!isTrusted(source)) {
                break;
            }
            source = next;
        }
        return source;
    }

    private boolean isTrusted(String address) {
        return address.matches("[0-9a-fA-F:.]{2,45}") && trusted.stream().anyMatch(m -> m.matches(address));
    }
}
