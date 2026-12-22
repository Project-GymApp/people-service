package com.virtue.people.events;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxRepository extends JpaRepository<OutboxRecord, UUID> {

    List<OutboxRecord> findByPublishedAtIsNullAndAttemptsLessThanOrderByOccurredAtAsc(int maxAttempts, Limit limit);
}
