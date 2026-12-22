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

        TenantContext.set(IsolationFixtures.TENANT_B);
        Object second = transactions.execute(status -> entityManager
                .createNativeQuery("SELECT current_setting('virtue.tenant_id', true)")
                .getSingleResult());
        assertThat(second).isEqualTo(IsolationFixtures.TENANT_B.toString());
    }
}
