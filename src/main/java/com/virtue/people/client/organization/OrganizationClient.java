package com.virtue.people.client.organization;

import com.virtue.people.api.error.ApiException;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class OrganizationClient {

    private static final Logger log = LoggerFactory.getLogger(OrganizationClient.class);

    private final RestClient restClient;

    public OrganizationClient(
            @Value("${virtue.clients.organization.base-url:http://organization-service:8081}")
            String baseUrl,
            @Value("${virtue.clients.organization.timeout:2s}") Duration timeout) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(timeout);
        requestFactory.setReadTimeout(timeout);
        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public Optional<Branch> findBranch(UUID branchId) {
        try {
            return restClient.get()
                    .uri("/internal/v1/branches/{branchId}", branchId)
                    .headers(headers -> staffSession().ifPresent(headers::setBearerAuth))
                    .exchange((request, response) -> {
                        if (response.getStatusCode().value() == 404) {
                            return Optional.<Branch>empty();
                        }
                        if (response.getStatusCode().isError()) {
                            throw new RestClientException(
                                    "Organization answered " + response.getStatusCode());
                        }
                        return Optional.ofNullable(response.bodyTo(Branch.class));
                    });
        } catch (RestClientException e) {
            log.warn("Could not reach Organization to verify branch {}", branchId, e);
            throw ApiException.dependencyUnavailable(
                    "The branch could not be verified right now. Try again shortly.");
        }
    }

    private static Optional<String> staffSession() {
        return SecurityContextHolder.getContext().getAuthentication()
                instanceof JwtAuthenticationToken session
                ? Optional.of(session.getToken().getTokenValue())
                : Optional.empty();
    }

    public record Branch(UUID branchId, String name, String status, String city) {

        public boolean isActive() {
            return "ACTIVE".equals(status);
        }
    }
}
