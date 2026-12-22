package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class RlsDirectTest extends IntegrationTestBase {

    private static final String[] TENANT_SCOPED_TABLES = {
        "users", "positions", "staff", "clients", "user_fields", "user_field_values"
    };

    @BeforeEach
    void seedTwoGyms() throws SQLException {
        try (Connection connection = ownerConnection()) {
            IsolationFixtures.seed(connection);
        }
    }

    @Test
    @DisplayName("no tenant set: every table reads as empty, not as everything")
    void readsWithoutTenantReturnNothing() throws SQLException {
        try (Connection connection = appConnection(); Statement statement = connection.createStatement()) {
            for (String table : TENANT_SCOPED_TABLES) {
                try (ResultSet rs = statement.executeQuery("SELECT count(*) FROM " + table)) {
                    rs.next();
                    assertThat(rs.getInt(1))
                            .as("%s read with no tenant context", table)
                            .isZero();
                }
            }
        }
    }

    @Test
    @DisplayName("tenant set: reads return that gym's people and nobody else's")
    void readsWithTenantReturnOnlyThatTenant() throws SQLException {
        try (Connection connection = appConnection()) {
            IsolationFixtures.setTenant(connection, IsolationFixtures.TENANT_A);
            try (Statement statement = connection.createStatement();
                    ResultSet rs = statement.executeQuery(
                            "SELECT count(*) FROM users WHERE tenant_id <> '"
                                    + IsolationFixtures.TENANT_A + "'")) {
                rs.next();
                assertThat(rs.getInt(1)).isZero();
            }

            try (Statement statement = connection.createStatement();
                    ResultSet rs = statement.executeQuery("SELECT count(*) FROM users")) {
                rs.next();
                assertThat(rs.getInt(1)).isPositive();
            }
        }
    }

    @Test
    @DisplayName("a blank tenant setting reads as empty rather than failing")
    void blankTenantSettingIsTolerated() throws SQLException {
        try (Connection connection = appConnection(); Statement statement = connection.createStatement()) {
            statement.execute("SELECT set_config('virtue.tenant_id', '', false)");
            try (ResultSet rs = statement.executeQuery("SELECT count(*) FROM users")) {
                rs.next();
                assertThat(rs.getInt(1)).isZero();
            }
        }
    }
}
