package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.security.TenantContext;
import com.virtue.people.support.IntegrationTestBase;
import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * The difference that ruled out application-layer filtering.
 *
 * <p>A Hibernate tenant filter or a repository convention protects the queries
 * that go through it. One native query — a report, an optimisation, a migration
 * helper — steps around it and reads every gym. The policy does not care how the
 * statement was written.
 */
class RlsNativeQueryTest extends IntegrationTestBase {

    @Autowired
    private EntityManager entityManager;

    @BeforeEach
    void seedTwoGyms() throws SQLException {
        try (Connection connection = ownerConnection()) {
            IsolationFixtures.seed(connection);
        }
        TenantContext.set(IsolationFixtures.TENANT_A);
    }

    @AfterEach
    void clearTenant() {
        TenantContext.clear();
    }

    @Test
    @Transactional
    @DisplayName("a native query through the ORM still sees only this gym")
    void nativeQueryIsStillScoped() {
        @SuppressWarnings("unchecked")
        List<Object> foreignRows = entityManager
                .createNativeQuery("SELECT id FROM users WHERE tenant_id = :other")
                .setParameter("other", IsolationFixtures.TENANT_B)
                .getResultList();

        assertThat(foreignRows).isEmpty();
    }

    @Test
    @Transactional
    @DisplayName("a native count sees this gym's people and no others")
    void nativeCountIsScopedToThisTenant() {
        Number visible = (Number) entityManager
                .createNativeQuery("SELECT count(*) FROM users")
                .getSingleResult();
        Number thisTenant = (Number) entityManager
                .createNativeQuery("SELECT count(*) FROM users WHERE tenant_id = :tenant")
                .setParameter("tenant", IsolationFixtures.TENANT_A)
                .getSingleResult();

        assertThat(visible.longValue()).isEqualTo(thisTenant.longValue()).isPositive();
    }
}
