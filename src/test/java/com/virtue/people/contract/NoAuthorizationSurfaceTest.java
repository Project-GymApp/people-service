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

class NoAuthorizationSurfaceTest extends IntegrationTestBase {

    private static final List<String> AUTHORIZATION_VOCABULARY =
            List.of("role", "permission", "perms", "grant", "privilege", "credential",
                    "password", "session", "token", "login", "signin", "sign-in");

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
