package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.virtue.people.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PersonStatusInvariantTest extends IntegrationTestBase {

    @Test
    @DisplayName("deactivating a person with an active employee profile is refused")
    void personCannotGoInactiveWhileEmployeeProfileIsActive() throws SQLException {
        try (Connection owner = ownerConnection()) {
            UUID person = newPerson(owner);
            UUID position = IsolationFixtures.positionIfAbsent(owner, IsolationFixtures.TENANT_A,
                    "Recepcionista");
            IsolationFixtures.staff(owner, IsolationFixtures.TENANT_A, person, position, "ACTIVE");

            assertThatThrownBy(() -> setPersonStatus(owner, person, "INACTIVE"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("active profile under an inactive person");
        }
    }

    @Test
    @DisplayName("activating a profile under an inactive person is refused")
    void profileCannotGoActiveUnderAnInactivePerson() throws SQLException {
        try (Connection owner = ownerConnection()) {
            UUID person = newPerson(owner);
            UUID client = IsolationFixtures.client(owner, IsolationFixtures.TENANT_A, person,
                    "INACTIVE");
            setPersonStatus(owner, person, "INACTIVE");

            assertThatThrownBy(() -> setClientStatus(owner, client, "ACTIVE"))
                    .isInstanceOf(SQLException.class)
                    .hasMessageContaining("active profile under an inactive person");
        }
    }

    @Test
    @DisplayName("deactivating person and profiles together commits, in either order")
    void deactivatingTogetherIsAccepted() throws SQLException {
        try (Connection owner = ownerConnection()) {
            owner.setAutoCommit(false);
            UUID person = newPerson(owner);
            UUID client = IsolationFixtures.client(owner, IsolationFixtures.TENANT_A, person,
                    "ACTIVE");

            assertThatCode(() -> {
                setPersonStatus(owner, person, "INACTIVE");
                setClientStatus(owner, client, "INACTIVE");
                owner.commit();
            }).doesNotThrowAnyException();
            owner.setAutoCommit(true);
        }
    }

    private UUID newPerson(Connection connection) throws SQLException {
        return IsolationFixtures.person(connection, IsolationFixtures.TENANT_A,
                "status-" + UUID.randomUUID() + "@example.com", "DOC-" + UUID.randomUUID(),
                "Estado", "Prueba");
    }

    private void setPersonStatus(Connection connection, UUID personId, String status)
            throws SQLException {
        try (PreparedStatement s =
                connection.prepareStatement("UPDATE users SET status = ? WHERE id = ?")) {
            s.setString(1, status);
            s.setObject(2, personId);
            s.executeUpdate();
        }
    }

    private void setClientStatus(Connection connection, UUID clientId, String status)
            throws SQLException {
        try (PreparedStatement s =
                connection.prepareStatement("UPDATE clients SET status = ? WHERE id = ?")) {
            s.setString(1, status);
            s.setObject(2, clientId);
            s.executeUpdate();
        }
    }
}
