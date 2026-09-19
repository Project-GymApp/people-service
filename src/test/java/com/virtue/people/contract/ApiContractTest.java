package com.virtue.people.contract;

import static org.assertj.core.api.Assertions.assertThat;

import com.virtue.people.support.IntegrationTestBase;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.yaml.snakeyaml.Yaml;

/**
 * The published document and the running service must describe the same API.
 *
 * <p>Checked against the live routing table rather than against source, so a
 * route added without a line in the contract fails the build — which is the only
 * way a contract stays true of a service that keeps being worked on.
 */
class ApiContractTest extends IntegrationTestBase {

    @Autowired
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    @DisplayName("every tenant-facing route the service serves is in the contract")
    void everyRouteIsDocumented() {
        Set<String> documented = documentedPaths();

        List<String> undocumented = servedPaths("/api/v1/").stream()
                .filter(path -> !documented.contains(path))
                .toList();

        assertThat(undocumented)
                .as("routes serving without a contract line")
                .isEmpty();
    }

    @Test
    @DisplayName("every route the contract promises is actually served")
    void everyDocumentedRouteExists() {
        Set<String> served = servedPaths("/api/v1/");

        List<String> promised = documentedPaths().stream()
                .filter(path -> path.startsWith("/api/v1/"))
                .filter(path -> !served.contains(path))
                .toList();

        // A contract that promises what nobody serves is worse than none: a
        // consumer builds against it and discovers the gap in production.
        assertThat(promised).as("documented routes nobody serves").isEmpty();
    }

    @Test
    @DisplayName("the internal contract matches the internal routes")
    void internalContractMatchesItsRoutes() {
        Set<String> documented = pathsOf("/openapi/internal-v1.yaml");
        Set<String> served = servedPaths("/internal/v1/");

        assertThat(served).isNotEmpty();
        assertThat(documented).containsExactlyInAnyOrderElementsOf(served);
    }

    @Test
    @DisplayName("no delete route exists on any documented surface")
    void nothingIsEverDeleted() {
        List<String> deleteRoutes = handlerMapping.getHandlerMethods().keySet().stream()
                .filter(info -> info.getMethodsCondition().getMethods().stream()
                        .anyMatch(method -> method.name().equals("DELETE")))
                .flatMap(info -> patternsOf(info).stream())
                .filter(path -> path.startsWith("/api/v1/") || path.startsWith("/internal/v1/"))
                .toList();

        assertThat(deleteRoutes)
                .as("Constitution VII: history is never destroyed")
                .isEmpty();
    }

    private Set<String> documentedPaths() {
        return pathsOf("/openapi/api-v1.yaml");
    }

    @SuppressWarnings("unchecked")
    private Set<String> pathsOf(String resource) {
        try (InputStream yaml = getClass().getResourceAsStream(resource)) {
            Map<String, Object> contract = (Map<String, Object>) new Yaml().load(yaml);
            return ((Map<String, Object>) contract.get("paths")).keySet();
        } catch (Exception e) {
            throw new IllegalStateException("The contract " + resource + " is missing", e);
        }
    }

    private Set<String> servedPaths(String prefix) {
        return handlerMapping.getHandlerMethods().keySet().stream()
                .flatMap(info -> patternsOf(info).stream())
                .filter(path -> path.startsWith(prefix))
                .collect(Collectors.toSet());
    }

    private static List<String> patternsOf(RequestMappingInfo info) {
        return info.getPathPatternsCondition() == null
                ? List.of()
                : info.getPathPatternsCondition().getPatternValues().stream().toList();
    }
}
