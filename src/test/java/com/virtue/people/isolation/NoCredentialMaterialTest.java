package com.virtue.people.isolation;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.IntegrationTestBase;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NoCredentialMaterialTest extends IntegrationTestBase {

    private static final List<String> CREDENTIAL_VOCABULARY = List.of(
            "password", "passwd", "hash", "secret", "credential", "token",
            "last_login", "last_sign_in", "failed_attempt", "otp", "salt", "pin");

    @Test
    @DisplayName("no column in the schema resembles credential material")
    void schemaHoldsNoCredentialColumn() throws SQLException {
        List<String> offending = new ArrayList<>();

        try (Connection connection = ownerConnection();
                PreparedStatement s = connection.prepareStatement(
                        "SELECT table_name, column_name FROM information_schema.columns "
                                + "WHERE table_schema = 'public'");
                ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                String column = rs.getString("column_name").toLowerCase(Locale.ROOT);
                if (CREDENTIAL_VOCABULARY.stream().anyMatch(column::contains)) {
                    offending.add(rs.getString("table_name") + "." + column);
                }
            }
        }

        assertThat(offending)
                .as("credential material belongs to the Auth Service and nowhere else; a registration that waits "
                        + "keeps the fingerprints of its link and of the addresses it counts")
                .containsExactlyInAnyOrder("registrations.link_hash", "registrations.correction_hash",
                        "registration_messages.source_hash", "registration_messages.email_hash");
    }

    @Test
    @DisplayName("the person table carries none of the ERD's account columns")
    void personTableHasNoAccountColumns() throws SQLException {
        List<String> columns = new ArrayList<>();

        try (Connection connection = ownerConnection();
                PreparedStatement s = connection.prepareStatement(
                        "SELECT column_name FROM information_schema.columns "
                                + "WHERE table_schema = 'public' AND table_name = 'users'");
                ResultSet rs = s.executeQuery()) {
            while (rs.next()) {
                columns.add(rs.getString(1));
            }
        }

        assertThat(columns).isNotEmpty();
        assertThat(columns).doesNotContain("password_hash", "last_login_at");
    }
}
