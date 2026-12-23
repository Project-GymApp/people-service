package com.virtue.people.domain.client;

import java.util.UUID;

public record DocumentMatch(UUID userId, UUID clientId, UUID staffId, String displayName) {
}
