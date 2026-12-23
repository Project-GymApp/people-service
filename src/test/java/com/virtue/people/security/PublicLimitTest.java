package com.virtue.people.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.mock.web.MockHttpServletRequest;

class PublicLimitTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", value = {
        "10.0.0.2    | -                          | 10.0.0.2",
        "10.0.0.2    | 203.0.113.7                | 203.0.113.7",
        "10.0.0.2    | 198.51.100.1, 203.0.113.7  | 203.0.113.7",
        "10.0.0.2    | 203.0.113.7, 192.168.1.4   | 203.0.113.7",
        "10.0.0.2    | 10.0.0.9                   | 10.0.0.9",
        "10.0.0.2    | 1.2.3.4, nonsense          | nonsense",
        "203.0.113.9 | 198.51.100.1               | 203.0.113.9",
        "127.0.0.1   | 203.0.113.7                | 127.0.0.1"})
    @DisplayName("an address is believed only as far as trusted proxies wrote it")
    void believesTheEdge(String remote, String forwarded, String source) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remote);
        if (forwarded != null) {
            request.addHeader("X-Forwarded-For", forwarded);
        }
        assertThat(new SourceAddress("uniquelocal").of(request)).isEqualTo(source);
    }

    @Test
    @DisplayName("refuses the request past the limit, says how long to wait, and starts again after the hour")
    void countsAnHour() {
        AtomicLong now = new AtomicLong();
        SourceLimit limit = new SourceLimit(2, now::get);
        assertThat(limit.retryAfterSeconds("a")).isEmpty();
        assertThat(limit.retryAfterSeconds("a")).isEmpty();
        now.set(600_000);
        assertThat(limit.retryAfterSeconds("a")).hasValue(3000);
        assertThat(limit.retryAfterSeconds("b")).isEmpty();
        now.set(3_600_000);
        assertThat(limit.retryAfterSeconds("a")).isEmpty();
    }
}
