package com.virtue.people.domain.registration;

import com.virtue.people.api.error.TooManyRequests;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

@Component
class RegistrationMessages {

    private static final Duration WINDOW = Duration.ofHours(1);

    private final JdbcClient jdbc;
    private final SecretKeySpec key;
    private final int perSource;
    private final int perEmail;
    private final int perGym;

    RegistrationMessages(JdbcClient jdbc,
            @Value("${virtue.registration.limit-key}") String key,
            @Value("${virtue.registration.messages-per-source-hour}") int perSource,
            @Value("${virtue.registration.messages-per-email-hour}") int perEmail,
            @Value("${virtue.registration.messages-per-gym-hour}") int perGym) {
        if (key.length() < 16) {
            throw new IllegalStateException("RATE_LIMIT_KEY needs at least 16 characters");
        }
        this.jdbc = jdbc;
        this.key = new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        this.perSource = perSource;
        this.perEmail = perEmail;
        this.perGym = perGym;
    }

    void count(String source, String email, UUID tenantId, Instant now) {
        String sourceHash = hash("source:" + source);
        String emailHash = hash("email:" + email.toLowerCase(Locale.ROOT));
        long wait = List.of(
                        secondsPast("source_hash", sourceHash, perSource, now),
                        secondsPast("email_hash", emailHash, perEmail, now),
                        secondsPast("tenant_id", tenantId, perGym, now))
                .stream().mapToLong(Long::longValue).max().orElse(0);
        if (wait > 0) {
            throw new TooManyRequests(wait);
        }
        jdbc.sql("INSERT INTO registration_messages (id, source_hash, email_hash, tenant_id, created_at) "
                        + "VALUES (?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), sourceHash, emailHash, tenantId, Timestamp.from(now)).update();
    }

    private long secondsPast(String column, Object value, int limit, Instant now) {
        Instant since = now.minus(WINDOW);
        return jdbc.sql("SELECT count(*) AS sent, min(created_at) AS first FROM registration_messages WHERE "
                        + column + " = ? AND created_at > ?")
                .params(value, Timestamp.from(since))
                .query((row, n) -> row.getInt("sent") < limit ? 0L
                        : Math.max(1, Duration.between(since, row.getTimestamp("first").toInstant()).toSeconds() + 1))
                .single();
    }

    private String hash(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HmacSHA256 is required of every JVM", e);
        }
    }
}
