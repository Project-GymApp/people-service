package com.virtue.people.support;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTestBase {

    public static final String APP_ROLE = "virtue_people_app";
    public static final String APP_PASSWORD = "test_app_password";

    public static final int OPERATOR_PORT = 19082;
    public static final int MANAGEMENT_PORT = 19182;
    public static final String OPERATOR_CREDENTIAL = "test_operator_credential";

    private static final String EXTERNAL_URL = System.getenv("TEST_DB_URL");
    private static final String EXTERNAL_OWNER =
            System.getenv().getOrDefault("TEST_DB_OWNER", "virtue_people_owner");
    private static final String EXTERNAL_OWNER_PASSWORD =
            System.getenv().getOrDefault("TEST_DB_OWNER_PASSWORD", "owner_password");

    private static final PostgreSQLContainer<?> POSTGRES;

    static {
        if (EXTERNAL_URL == null) {
            POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("people")
                    .withUsername("virtue_people_owner")
                    .withPassword("owner_password");
            POSTGRES.start();
        } else {
            POSTGRES = null;
        }
    }

    private static String jdbcUrl() {
        return EXTERNAL_URL != null ? EXTERNAL_URL : POSTGRES.getJdbcUrl();
    }

    private static String ownerUser() {
        return EXTERNAL_URL != null ? EXTERNAL_OWNER : POSTGRES.getUsername();
    }

    private static String ownerPassword() {
        return EXTERNAL_URL != null ? EXTERNAL_OWNER_PASSWORD : POSTGRES.getPassword();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.flyway.url", IntegrationTestBase::jdbcUrl);
        registry.add("spring.flyway.user", IntegrationTestBase::ownerUser);
        registry.add("spring.flyway.password", IntegrationTestBase::ownerPassword);
        registry.add("spring.flyway.placeholders.appRole", () -> APP_ROLE);
        registry.add("spring.flyway.placeholders.appPassword", () -> APP_PASSWORD);

        registry.add("spring.datasource.url", IntegrationTestBase::jdbcUrl);
        registry.add("spring.datasource.username", () -> APP_ROLE);
        registry.add("spring.datasource.password", () -> APP_PASSWORD);

        registry.add("virtue.security.jwt.public-key", TestTokens::publicKeyBase64);
        registry.add("virtue.security.jwt.jwks-uri", () -> "");

        registry.add("virtue.operator.port", () -> String.valueOf(OPERATOR_PORT));

        registry.add("virtue.clients.organization.base-url",
                () -> "http://localhost:" + FakeOrganization.start());
        registry.add("virtue.service-credentials.token-uri",
                () -> "http://localhost:" + FakeOrganization.start() + "/oauth/token");
        registry.add("virtue.service-credentials.key-id", () -> "test-1");
        registry.add("virtue.service-credentials.private-key", TestTokens::privateKeyBase64);
        registry.add("management.server.port", () -> String.valueOf(MANAGEMENT_PORT));
    }

    public static Connection appConnection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl(), APP_ROLE, APP_PASSWORD);
    }

    public static Connection ownerConnection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl(), ownerUser(), ownerPassword());
    }
}
