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

/**
 * Contract C5 — the branch a person is being assigned to.
 *
 * <p>The only service this one calls. It gates a write, so it fails closed: if
 * Organization cannot be reached the assignment is refused rather than recorded
 * unvalidated (spec FR-032). Every operation that does not need a branch keeps
 * working, which is what lets this service start and serve with nothing else
 * running (FR-102).
 *
 * <p>It forwards the staff member's session: C5 accepts no other credential
 * (001 C21), so this service never needs one of its own.
 *
 * <h2>One attempt, no retry</h2>
 * A staff member is waiting, and a second attempt against an unreachable service
 * costs another two seconds to reach the same answer. The retry belongs to the
 * person, who can see the failure, not to a thread holding a request open.
 *
 * <p>Calls are made outside any open transaction (FR-105, 001 FR-242), so a slow
 * answer never holds a database lock.
 */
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

    /**
     * @return empty when the branch does not exist in this tenant
     * @throws ApiException when Organization cannot be reached, so the caller
     *     refuses rather than recording a branch that may not exist
     */
    public Optional<Branch> findBranch(UUID branchId) {
        try {
            return restClient.get()
                    .uri("/internal/v1/branches/{branchId}", branchId)
                    // C5 takes the signed-in staff member's session, and the
                    // tenant from it (001 C21). Without one the call goes out
                    // bare, Organization refuses it, and this refuses too.
                    .headers(headers -> staffSession().ifPresent(headers::setBearerAuth))
                    .exchange((request, response) -> {
                        // 404 is an answer, not a failure: the branch is not this
                        // gym's, or is not a branch. Deserialising the empty body
                        // would produce a Branch with a null status, which then
                        // reads as "inactive" and refuses for the wrong reason.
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

    /** Only the fields this service needs; the rest of a branch is not its business. */
    public record Branch(UUID branchId, String name, String status, String city) {

        public boolean isActive() {
            return "ACTIVE".equals(status);
        }
    }
}
