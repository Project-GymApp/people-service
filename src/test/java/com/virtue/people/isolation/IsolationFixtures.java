package com.virtue.people.isolation;

import com.virtue.people.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

/**
 * Two-gym seed data shared by the isolation tests.
 *
 * <p>Seeded as the owner, which in a test database is a superuser and so is not
 * subject to the policies. That is the point: the fixtures need rows the
 * application role must not be able to see.
 *
 * <p>Idempotent, because several test classes seed the same two gyms into one
 * shared database and each runs in its own transaction. A strict insert would
 * make the second class to run fail on a unique index rather than on anything it
 * was testing.
 */
final class IsolationFixtures {

    static final UUID TENANT_A = UUID.fromString("aaaaaaaa-1111-1111-1111-111111111111");
    static final UUID TENANT_B = UUID.fromString("bbbbbbbb-2222-2222-2222-222222222222");

    /** The same person, in both gyms. Two unrelated records (spec FR-063). */
    static final String SHARED_EMAIL = "maria@example.com";
    static final String SHARED_DOCUMENT = "1020304050";

    private IsolationFixtures() {
    }

    static void seed(Connection owner) throws SQLException {
        personIfAbsent(owner, TENANT_A, SHARED_EMAIL, SHARED_DOCUMENT, "Maria", "Ruiz");
        personIfAbsent(owner, TENANT_B, SHARED_EMAIL, SHARED_DOCUMENT, "Maria", "Ruiz");
    }

    static UUID personIfAbsent(Connection connection, UUID tenantId, String email,
            String documentNumber, String firstName, String lastName) throws SQLException {
        try (PreparedStatement s = connection.prepareStatement(
                "SELECT id FROM users WHERE tenant_id = ? AND lower(email) = lower(?)")) {
            s.setObject(1, tenantId);
            s.setString(2, email);
            try (ResultSet rs = s.executeQuery()) {
                if (rs.next()) {
                    return rs.getObject(1, UUID.class);
                }
            }
        }
        return person(connection, tenantId, email, documentNumber, firstName, lastName);
    }

    static UUID person(Connection connection, UUID tenantId, String email, String documentNumber,
            String firstName, String lastName) throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement s = connection.prepareStatement(
                "INSERT INTO users (id, tenant_id, document_type, document_number, first_name, "
                        + "last_name, email, status, created_at, updated_at) "
                        + "VALUES (?, ?, 'CC', ?, ?, ?, ?, 'ACTIVE', ?, ?)")) {
            s.setObject(1, id);
            s.setObject(2, tenantId);
            s.setString(3, documentNumber);
            s.setString(4, firstName);
            s.setString(5, lastName);
            s.setString(6, email);
            s.setObject(7, now());
            s.setObject(8, now());
            s.executeUpdate();
        }
        return id;
    }

    static UUID positionIfAbsent(Connection connection, UUID tenantId, String name)
            throws SQLException {
        try (PreparedStatement s = connection.prepareStatement(
                "SELECT id FROM positions WHERE tenant_id = ? AND lower(name) = lower(?)")) {
            s.setObject(1, tenantId);
            s.setString(2, name);
            try (ResultSet rs = s.executeQuery()) {
                if (rs.next()) {
                    return rs.getObject(1, UUID.class);
                }
            }
        }
        UUID id = UUID.randomUUID();
        try (PreparedStatement s = connection.prepareStatement(
                "INSERT INTO positions (id, tenant_id, name, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'ACTIVE', ?, ?)")) {
            s.setObject(1, id);
            s.setObject(2, tenantId);
            s.setString(3, name);
            s.setObject(4, now());
            s.setObject(5, now());
            s.executeUpdate();
        }
        return id;
    }

    static UUID client(Connection connection, UUID tenantId, UUID userId, String status)
            throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement s = connection.prepareStatement(
                "INSERT INTO clients (id, tenant_id, user_id, registration_date, status, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            s.setObject(1, id);
            s.setObject(2, tenantId);
            s.setObject(3, userId);
            s.setObject(4, LocalDate.now());
            s.setString(5, status);
            s.setObject(6, now());
            s.setObject(7, now());
            s.executeUpdate();
        }
        return id;
    }

    static UUID staff(Connection connection, UUID tenantId, UUID userId, UUID positionId,
            String status) throws SQLException {
        UUID id = UUID.randomUUID();
        try (PreparedStatement s = connection.prepareStatement(
                "INSERT INTO staff (id, tenant_id, user_id, position_id, status, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            s.setObject(1, id);
            s.setObject(2, tenantId);
            s.setObject(3, userId);
            s.setObject(4, positionId);
            s.setString(5, status);
            s.setObject(6, now());
            s.setObject(7, now());
            s.executeUpdate();
        }
        return id;
    }

    static void setTenant(Connection connection, UUID tenantId) throws SQLException {
        try (PreparedStatement s =
                connection.prepareStatement("SELECT set_config('virtue.tenant_id', ?, false)")) {
            s.setString(1, tenantId.toString());
            s.execute();
        }
    }

    static java.time.OffsetDateTime now() {
        return Instant.now().atOffset(ZoneOffset.UTC);
    }

    static Connection owner() throws SQLException {
        return IntegrationTestBase.ownerConnection();
    }

    static Connection app() throws SQLException {
        return IntegrationTestBase.appConnection();
    }
}
