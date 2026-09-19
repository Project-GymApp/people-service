package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.security.TenantContext;
import com.virtue.people.support.IntegrationTestBase;
import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Proves the tenant scope reaches the database session because the datasource
 * puts it there, not because a caller remembered to.
 *
 * <p>The tests set the context and then open a transaction, mirroring
 * production: the tenant is read from the verified token before a controller is
 * reached, and the transaction begins inside the service method. Annotating the
 * class {@code @Transactional} would begin the transaction before the test body
 * could establish anything and exercise an ordering that never happens at
 * runtime.
 *
 * <p>When the ordering is violated anyway, the scope is simply absent and reads
 * return nothing. That is the fail-closed direction: the mistake yields no data
 * rather than everyone's.
 */
class TenantVariableRequiredTest extends IntegrationTestBase {

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private TransactionTemplate transactions;

    @BeforeEach
    void seedTwoGyms() throws SQLException {
        try (Connection owner = IsolationFixtures.owner()) {
            IsolationFixtures.seed(owner);
        }
    }

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("with a tenant in context, the scope reaches the session by itself")
    void tenantContextReachesTheSession() {
        TenantContext.set(IsolationFixtures.TENANT_A);

        Object setting = transactions.execute(status -> entityManager
                .createNativeQuery("SELECT current_setting('virtue.tenant_id', true)")
                .getSingleResult());

        assertThat(setting).isEqualTo(IsolationFixtures.TENANT_A.toString());
    }

    @Test
    @DisplayName("a gym sees only its own people, without any query saying so")
    void readsAreScopedWithoutBeingFiltered() {
        TenantContext.set(IsolationFixtures.TENANT_A);

        Number visible = transactions.execute(status -> (Number) entityManager
                // No WHERE clause anywhere: the policy is what limits this.
                .createNativeQuery("SELECT count(*) FROM users")
                .getSingleResult());
        Number ofThisGym = transactions.execute(status -> (Number) entityManager
                .createNativeQuery("SELECT count(*) FROM users WHERE tenant_id = :tenant")
                .setParameter("tenant", IsolationFixtures.TENANT_A)
                .getSingleResult());

        assertThat(visible.longValue()).isEqualTo(ofThisGym.longValue()).isPositive();
    }

    @Test
    @DisplayName("without a tenant in context, nothing is published and nothing is readable")
    void withoutTenantContextNothingIsReadable() {
        TenantContext.clear();

        // Either unset, or reverted to blank by a previous transaction on this
        // pooled connection. Both mean "no tenant", and NULLIF in the policy
        // makes them behave identically.
        Object setting = transactions.execute(status -> entityManager
                .createNativeQuery("SELECT current_setting('virtue.tenant_id', true)")
                .getSingleResult());
        assertThat(setting).satisfiesAnyOf(
                value -> assertThat(value).isNull(),
                value -> assertThat(value).isEqualTo(""));

        Number count = transactions.execute(status -> (Number) entityManager
                .createNativeQuery("SELECT count(*) FROM users")
                .getSingleResult());
        assertThat(count.intValue()).isZero();
    }

    @Test
    @DisplayName("one gym's scope does not survive into another's transaction")
    void scopeDoesNotLeakBetweenTransactions() {
        TenantContext.set(IsolationFixtures.TENANT_A);
        Object first = transactions.execute(status -> entityManager
                .createNativeQuery("SELECT current_setting('virtue.tenant_id', true)")
                .getSingleResult());
        assertThat(first).isEqualTo(IsolationFixtures.TENANT_A.toString());

        // A different gym on the same pooled connection. SET LOCAL bound the
        // previous value to its own transaction, so nothing carries over.
        TenantContext.set(IsolationFixtures.TENANT_B);
        Object second = transactions.execute(status -> entityManager
                .createNativeQuery("SELECT current_setting('virtue.tenant_id', true)")
                .getSingleResult());
        assertThat(second).isEqualTo(IsolationFixtures.TENANT_B.toString());
    }
}
