package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Catches the table somebody adds later without its policy.
 *
 * <p>Such a table works perfectly in every functional test and leaks every row
 * across every gym. The only way to notice is to assert the property of the
 * schema itself, which is why table and policy live in one migration and why
 * this test exists.
 */
class SchemaAuditTest extends IntegrationTestBase {

    /** The outbox is deliberately unscoped: the relay is a system actor. */
    private static final List<String> NOT_TENANT_SCOPED = List.of("outbox", "flyway_schema_history");

    @Test
    @DisplayName("every table with a tenant_id has row-level security enabled and forced")
    void everyTenantScopedTableIsProtected() throws SQLException {
        List<String> unprotected = new ArrayList<>();

        try (Connection connection = ownerConnection();
                PreparedStatement s = connection.prepareStatement(
                        "SELECT c.relname, c.relrowsecurity, c.relforcerowsecurity "
                                + "FROM pg_class c "
                                + "JOIN pg_namespace n ON n.oid = c.relnamespace "
                                + "WHERE n.nspname = 'public' AND c.relkind = 'r' "
                                + "AND EXISTS (SELECT 1 FROM information_schema.columns col "
                                + "            WHERE col.table_name = c.relname "
                                + "              AND col.column_name = 'tenant_id')");
                ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                String table = rs.getString(1);
                if (NOT_TENANT_SCOPED.contains(table)) {
                    continue;
                }
                if (!rs.getBoolean(2) || !rs.getBoolean(3)) {
                    unprotected.add(table);
                }
            }
        }

        assertThat(unprotected)
                .as("tables carrying tenant_id without ENABLE and FORCE ROW LEVEL SECURITY")
                .isEmpty();
    }

    @Test
    @DisplayName("every protected table's policy covers writes as well as reads")
    void everyPolicyHasBothUsingAndWithCheck() throws SQLException {
        List<String> readOnlyPolicies = new ArrayList<>();

        try (Connection connection = ownerConnection();
                PreparedStatement s = connection.prepareStatement(
                        "SELECT tablename, qual, with_check FROM pg_policies "
                                + "WHERE schemaname = 'public' AND policyname = 'tenant_isolation'");
                ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                // A USING-only policy passes every read test and still lets one
                // gym plant rows in another.
                if (rs.getString(2) == null || rs.getString(3) == null) {
                    readOnlyPolicies.add(rs.getString(1));
                }
            }
        }

        assertThat(readOnlyPolicies).as("policies without WITH CHECK").isEmpty();
    }
}
