package com.virtue.people.persistence;

import com.virtue.people.security.TenantContext;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Adopts a tenant part-way through a transaction.
 *
 * <p>Needed only by provisioning, which creates the tenant it then writes for:
 * the transaction begins with no tenant context, so the row-level security
 * policies would reject the configuration row it inserts moments later.
 *
 * <p>Everything else gets its scope from the verified token before its
 * transaction begins and must never call this.
 */
@Component
public class TenantScope {

    private final EntityManager entityManager;

    public TenantScope(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public void adopt(UUID tenantId) {
        entityManager
                .createNativeQuery("SELECT set_config('virtue.tenant_id', :tenantId, true)")
                .setParameter("tenantId", tenantId.toString())
                .getSingleResult();
        TenantContext.set(tenantId);
    }
}
