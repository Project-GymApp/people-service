package com.virtue.people.domain.registration;

import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

public record ShownGym(UUID tenantId, String slug, String name, ZoneId timezone, List<UUID> activeBranchIds) {
}
