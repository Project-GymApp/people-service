package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Asserts the application role is powerless in the two ways that matter.
 *
 * <p>Granting {@code BYPASSRLS} to it removes every isolation guarantee in this
 * service and breaks no functional test — nothing else in the build would
 * notice. Granting {@code DELETE} would make "nothing is ever deleted" a
 * convention rather than a property of the database.
 */
class DatabaseRoleTest extends IntegrationTestBase {

    private static final List<String> BUSINESS_TABLES = List.of(
            "users", "positions", "staff", "clients", "user_fields", "user_field_values");

    @Test
    @DisplayName("the application role is neither superuser nor BYPASSRLS")
    void applicationRoleCannotBypassPolicies() throws SQLException {
        try (Connection connection = ownerConnection();
                PreparedStatement s = connection.prepareStatement(
                        "SELECT rolsuper, rolbypassrls, rolcreatedb, rolcreaterole "
                                + "FROM pg_roles WHERE rolname = ?")) {
            s.setString(1, APP_ROLE);
            try (ResultSet rs = s.executeQuery()) {
                assertThat(rs.next()).as("the application role exists").isTrue();
                assertThat(rs.getBoolean("rolsuper")).as("superuser").isFalse();
                assertThat(rs.getBoolean("rolbypassrls")).as("BYPASSRLS").isFalse();
                assertThat(rs.getBoolean("rolcreatedb")).as("CREATEDB").isFalse();
                assertThat(rs.getBoolean("rolcreaterole")).as("CREATEROLE").isFalse();
            }
        }
    }

    @Test
    @DisplayName("the application role holds no DELETE on any business table")
    void applicationRoleCannotDeleteAnything() throws SQLException {
        try (Connection connection = ownerConnection()) {
            for (String table : BUSINESS_TABLES) {
                try (PreparedStatement s = connection.prepareStatement(
                        "SELECT has_table_privilege(?, ?, 'DELETE')")) {
                    s.setString(1, APP_ROLE);
                    s.setString(2, table);
                    try (ResultSet rs = s.executeQuery()) {
                        rs.next();
                        assertThat(rs.getBoolean(1))
                                .as("DELETE on %s — history is never destroyed", table)
                                .isFalse();
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("the application role does not own the tables")
    void applicationRoleIsNotTheOwner() throws SQLException {
        try (Connection connection = ownerConnection();
                PreparedStatement s = connection.prepareStatement(
                        "SELECT count(*) FROM pg_tables WHERE schemaname = 'public' "
                                + "AND tableowner = ?")) {
            s.setString(1, APP_ROLE);
            try (ResultSet rs = s.executeQuery()) {
                rs.next();
                // FORCE covers ownership, but defence in depth: an owner can
                // alter its own policies.
                assertThat(rs.getInt(1)).isZero();
            }
        }
    }
}
