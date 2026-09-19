package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.virtue.people.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A read-only policy passes every read test and still lets one gym plant rows in
 * another. {@code WITH CHECK} is what stops it, and this is what proves it is
 * there.
 */
class RlsWriteGuardTest extends IntegrationTestBase {

    @Test
    @DisplayName("a person cannot be inserted into another gym")
    void crossTenantInsertIsRefused() throws SQLException {
        try (Connection connection = appConnection()) {
            IsolationFixtures.setTenant(connection, IsolationFixtures.TENANT_A);

            assertThatThrownBy(() -> IsolationFixtures.person(connection,
                    IsolationFixtures.TENANT_B, "planted-" + UUID.randomUUID() + "@example.com",
                    "DOC-" + UUID.randomUUID(), "Planted", "Row"))
                    .isInstanceOf(SQLException.class);
        }
    }

    @Test
    @DisplayName("a person cannot be moved into another gym by update")
    void crossTenantUpdateIsRefused() throws SQLException {
        UUID person;
        try (Connection owner = ownerConnection()) {
            person = IsolationFixtures.person(owner, IsolationFixtures.TENANT_A,
                    "move-" + UUID.randomUUID() + "@example.com", "DOC-" + UUID.randomUUID(),
                    "Move", "Attempt");
        }

        try (Connection connection = appConnection()) {
            IsolationFixtures.setTenant(connection, IsolationFixtures.TENANT_A);
            try (PreparedStatement s = connection.prepareStatement(
                    "UPDATE users SET tenant_id = ? WHERE id = ?")) {
                s.setObject(1, IsolationFixtures.TENANT_B);
                s.setObject(2, person);
                assertThatThrownBy(s::executeUpdate).isInstanceOf(SQLException.class);
            }
        }
    }

    @Test
    @DisplayName("an update cannot reach another gym's person at all")
    void anotherTenantsRowIsNotVisibleToUpdate() throws SQLException {
        UUID personInB;
        try (Connection owner = ownerConnection()) {
            personInB = IsolationFixtures.person(owner, IsolationFixtures.TENANT_B,
                    "hidden-" + UUID.randomUUID() + "@example.com", "DOC-" + UUID.randomUUID(),
                    "Hidden", "Person");
        }

        try (Connection connection = appConnection()) {
            IsolationFixtures.setTenant(connection, IsolationFixtures.TENANT_A);
            try (PreparedStatement s = connection.prepareStatement(
                    "UPDATE users SET first_name = 'Rewritten' WHERE id = ?")) {
                s.setObject(1, personInB);
                // Not an error: the row simply is not there to update. Failing
                // loudly would itself confirm the identifier exists elsewhere.
                assertThat(s.executeUpdate()).isZero();
            }
        }

        try (Connection owner = ownerConnection();
                PreparedStatement s = owner.prepareStatement(
                        "SELECT first_name FROM users WHERE id = ?")) {
            s.setObject(1, personInB);
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                assertThat(rs.getString(1)).isEqualTo("Hidden");
            }
        }
    }
}
