package com.virtue.people.api.paging;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Defaults to 50, capped at 200. */
public record PageRequest(int limit, Optional<UUID> after) {

    public static final int DEFAULT_LIMIT = 50;
    public static final int MAX_LIMIT = 200;

    public static PageRequest of(Integer limit, String cursor) {
        int resolved = limit == null ? DEFAULT_LIMIT : limit;
        if (resolved < 1 || resolved > MAX_LIMIT) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION_FAILED,
                    "Invalid limit", "limit must be between 1 and " + MAX_LIMIT + ".");
        }
        return new PageRequest(resolved, decode(cursor));
    }

    /** Opaque to callers so its shape can change. */
    public static String encode(UUID lastId) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(lastId.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static Optional<UUID> decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return Optional.empty();
        }
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            return Optional.of(UUID.fromString(decoded));
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, ErrorTypes.VALIDATION_FAILED,
                    "Invalid cursor", "The cursor is not valid.");
        }
    }
}
