package com.virtue.people.events;

import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OutboxRepository extends JpaRepository<OutboxRecord, UUID> {

    /** Unpublished rows in occurrence order — the relay's drain query. */
    List<OutboxRecord> findByPublishedAtIsNullOrderByOccurredAtAsc(Limit limit);
}
