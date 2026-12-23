package com.virtue.people.events;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface OutboxRepository extends JpaRepository<OutboxRecord, UUID> {

    @Query("""
            select o from OutboxRecord o
            where o.publishedAt is null
              and ((o.kind = EVENT and o.attempts < :maxAttempts) or (o.kind = DELIVERY and o.expiresAt > :now))
            order by o.occurredAt
            """)
    List<OutboxRecord> pending(int maxAttempts, Instant now, Limit limit);

    @Modifying
    @Query("""
            update OutboxRecord o set o.payloadEncrypted = null, o.iv = null, o.authTag = null
            where o.kind = DELIVERY and o.expiresAt <= :now and o.payloadEncrypted is not null
            """)
    int emptyExpired(Instant now);
}
