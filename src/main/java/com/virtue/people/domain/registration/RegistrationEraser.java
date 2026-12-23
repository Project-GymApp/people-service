package com.virtue.people.domain.registration;

import com.virtue.people.persistence.TenantScope;
import com.virtue.people.security.TenantContext;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class RegistrationEraser {

    private static final int BATCH = 500;

    private record Due(UUID registrationId, UUID tenantId) {
    }

    private final JdbcClient jdbc;
    private final TenantScope tenantScope;
    private final TransactionTemplate transactions;

    RegistrationEraser(JdbcClient jdbc, TenantScope tenantScope, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.tenantScope = tenantScope;
        this.transactions = transactions;
    }

    @Scheduled(fixedDelayString = "${virtue.registration.erase-interval:30s}")
    public void erase() {
        try {
            while (eraseBatch() == BATCH) {
                TenantContext.clear();
            }
        } finally {
            TenantContext.clear();
        }
        transactions.executeWithoutResult(status ->
                jdbc.sql("DELETE FROM registration_messages WHERE created_at < now() - interval '1 day'").update());
    }

    private int eraseBatch() {
        return transactions.execute(status -> {
            List<Due> due = jdbc.sql("""
                            DELETE FROM registration_schedule WHERE registration_id IN (
                                SELECT registration_id FROM registration_schedule
                                WHERE expires_at <= now() ORDER BY expires_at LIMIT %d)
                            RETURNING registration_id, tenant_id
                            """.formatted(BATCH))
                    .query((row, n) -> new Due(row.getObject(1, UUID.class), row.getObject(2, UUID.class))).list();
            due.stream().collect(Collectors.groupingBy(Due::tenantId,
                            Collectors.mapping(Due::registrationId, Collectors.toList())))
                    .forEach((tenantId, ids) -> {
                        tenantScope.adopt(tenantId);
                        jdbc.sql("DELETE FROM registrations WHERE id IN (:ids)").param("ids", ids).update();
                    });
            return due.size();
        });
    }
}
