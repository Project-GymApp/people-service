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
 * The test that catches a unique index which forgot its {@code tenant_id}.
 *
 * <p>A unique index is checked against <em>every</em> row in the table,
 * including rows the current tenant's policy hides. So this is the one place
 * row-level security does not protect the service by itself: a global index on
 * {@code lower(email)} would refuse a registration in gym B because gym A
 * already holds that address — the refusal disclosing a person in another gym
 * (spec FR-063, SC-003).
 *
 * <p>No single-tenant fixture would ever notice. This one would.
 */
class UniquenessAcrossTenantsTest extends IntegrationTestBase {

    @Test
    @DisplayName("the same email and document exist independently in two gyms")
    void sameIdentityInTwoGymsIsTwoUnrelatedRecords() throws SQLException {
        String email = "collision-" + UUID.randomUUID() + "@example.com";
        String document = "DOC-" + UUID.randomUUID();

        try (Connection owner = ownerConnection()) {
            UUID inA = IsolationFixtures.person(owner, IsolationFixtures.TENANT_A, email, document,
                    "Maria", "Ruiz");
            UUID inB = IsolationFixtures.person(owner, IsolationFixtures.TENANT_B, email, document,
                    "Maria", "Ruiz");

            assertThat(inA).isNotEqualTo(inB);
            assertThat(countWithEmail(owner, email)).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("the same email twice in one gym is refused")
    void duplicateEmailWithinOneGymIsRefused() throws SQLException {
        String email = "duplicate-" + UUID.randomUUID() + "@example.com";

        try (Connection owner = ownerConnection()) {
            IsolationFixtures.person(owner, IsolationFixtures.TENANT_A, email,
                    "DOC-" + UUID.randomUUID(), "Ana", "Ruiz");

            assertThatThrownBy(() -> IsolationFixtures.person(owner, IsolationFixtures.TENANT_A,
                    email, "DOC-" + UUID.randomUUID(), "Ana", "Gomez"))
                    .isInstanceOf(SQLException.class);
        }
    }

    @Test
    @DisplayName("email uniqueness ignores letter case")
    void emailUniquenessIsCaseInsensitive() throws SQLException {
        String email = "Case-" + UUID.randomUUID() + "@Example.com";

        try (Connection owner = ownerConnection()) {
            IsolationFixtures.person(owner, IsolationFixtures.TENANT_A, email,
                    "DOC-" + UUID.randomUUID(), "Ana", "Ruiz");

            // Email is the sign-in identifier (001 contract C1). Two people
            // differing only in case would be an account-confusion defect in the
            // one field the platform authenticates against.
            assertThatThrownBy(() -> IsolationFixtures.person(owner, IsolationFixtures.TENANT_A,
                    email.toLowerCase(), "DOC-" + UUID.randomUUID(), "Ana", "Gomez"))
                    .isInstanceOf(SQLException.class);
        }
    }

    @Test
    @DisplayName("people with no email do not collide with each other")
    void peopleWithoutEmailDoNotCollide() throws SQLException {
        try (Connection owner = ownerConnection()) {
            // Without the partial predicate on the index, the second of these
            // fails — and a gym that records walk-ins without email addresses
            // could register exactly one of them.
            insertWithoutEmailOrDocument(owner, "Sin", "Correo");
            insertWithoutEmailOrDocument(owner, "Otro", "Anonimo");
        }
    }

    private void insertWithoutEmailOrDocument(Connection connection, String firstName,
            String lastName) throws SQLException {
        try (PreparedStatement s = connection.prepareStatement(
                "INSERT INTO users (id, tenant_id, first_name, last_name, status, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, 'ACTIVE', ?, ?)")) {
            s.setObject(1, UUID.randomUUID());
            s.setObject(2, IsolationFixtures.TENANT_A);
            s.setString(3, firstName);
            s.setString(4, lastName);
            s.setObject(5, IsolationFixtures.now());
            s.setObject(6, IsolationFixtures.now());
            s.executeUpdate();
        }
    }

    private int countWithEmail(Connection connection, String email) throws SQLException {
        try (PreparedStatement s = connection.prepareStatement(
                "SELECT count(*) FROM users WHERE lower(email) = lower(?)")) {
            s.setString(1, email);
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }
}
