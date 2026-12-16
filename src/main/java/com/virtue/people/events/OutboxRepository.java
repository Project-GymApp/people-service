package com.virtue.people.events;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxRepository extends JpaRepository<OutboxRecord, UUID> {

    /**
     * Unpublished rows still worth trying, in occurrence order — the relay's drain query.
     * Rows that used up their attempts stay for an operator to look at, but are left out
     * here: a full batch of them would otherwise stop every newer event.
     */
    List<OutboxRecord> findByPublishedAtIsNullAndAttemptsLessThanOrderByOccurredAtAsc(int maxAttempts, Limit limit);
}
