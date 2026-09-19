package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.IntegrationTestBase;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * This service owns who a person is and what they do for the gym. It owns
 * nothing about what they may do <em>in Virtue</em>: roles and permissions are
 * the Auth Service's, and a job title grants nothing (spec FR-027,
 * Constitution IX).
 *
 * <p>The rule is enforced against the actual routing table rather than against
 * the source, so a role endpoint added anywhere — a controller, a
 * configuration class, a helpfully-added convenience — fails the build.
 *
 * <p>Why it matters: the reason authorization lives in a separate service is
 * blast radius. A defect in client-record handling must not be able to become
 * permission escalation, and it cannot if there is no permission surface here to
 * escalate through.
 */
class NoAuthorizationSurfaceTest extends IntegrationTestBase {

    private static final List<String> AUTHORIZATION_VOCABULARY =
            List.of("role", "permission", "perms", "grant", "privilege", "credential",
                    "password", "session", "token", "login", "signin", "sign-in");

    /** Resolving a login identifier is not a login: it returns no secret. */
    private static final List<String> ALLOWED = List.of("/internal/v1/people/resolve-login");

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    @DisplayName("no route in this service mentions roles, permissions or credentials")
    void noAuthorizationRoutesExist() {
        List<String> offending = handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> patternsOf(info).stream())
                .filter(path -> !ALLOWED.contains(path))
                .filter(NoAuthorizationSurfaceTest::mentionsAuthorization)
                .toList();

        assertThat(offending)
                .as("authorization belongs to the Auth Service; nothing here may expose it")
                .isEmpty();
    }

    @Test
    @DisplayName("the routing table is not empty, so the rule is actually checking something")
    void theRuleHasSomethingToCheck() {
        // Without this, deleting every controller would make the test above pass.
        List<String> paths = handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> patternsOf(info).stream())
                .filter(path -> path.startsWith("/api/v1/"))
                .toList();

        assertThat(paths).isNotEmpty();
        assertThat(paths).anySatisfy(path -> assertThat(path).startsWith("/api/v1/clients"));
        assertThat(paths).anySatisfy(path -> assertThat(path).startsWith("/api/v1/staff"));
    }

    private static List<String> patternsOf(RequestMappingInfo info) {
        return info.getPathPatternsCondition() == null
                ? List.of()
                : info.getPathPatternsCondition().getPatternValues().stream().toList();
    }

    private static boolean mentionsAuthorization(String path) {
        String normalised = path.toLowerCase(Locale.ROOT);
        return AUTHORIZATION_VOCABULARY.stream().anyMatch(normalised::contains);
    }
}
