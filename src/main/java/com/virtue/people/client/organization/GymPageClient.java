package com.virtue.people.client.organization;

import com.virtue.people.api.error.ApiException;
import com.virtue.people.api.error.ErrorTypes;
import com.virtue.people.client.ServiceCredentials;
import com.virtue.people.domain.registration.ShownGym;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class GymPageClient {

    private static final Logger log = LoggerFactory.getLogger(GymPageClient.class);
    private static final String CODE = "[A-Za-z0-9-]{1,40}";

    private final RestClient restClient;
    private final ServiceCredentials tokens;

    public GymPageClient(
            @Value("${virtue.clients.organization.base-url}") String baseUrl,
            @Value("${virtue.clients.organization.timeout:2s}") Duration timeout,
            ServiceCredentials tokens) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(timeout);
        requestFactory.setReadTimeout(timeout);
        this.tokens = tokens;
        this.restClient = RestClient.builder().baseUrl(baseUrl).requestFactory(requestFactory).build();
    }

    public ShownGym shown(String slug) {
        if (!slug.matches(CODE)) {
            throw notShown();
        }
        ShownGym gym;
        try {
            gym = restClient.get()
                    .uri("/internal/v1/tenants/by-slug/{slug}/page", slug)
                    .headers(headers -> headers.setBearerAuth(tokens.forOrganization()))
                    .exchange((request, response) -> {
                        if (response.getStatusCode().value() == 404) {
                            return null;
                        }
                        if (response.getStatusCode().isError()) {
                            throw new RestClientException("Organization answered " + response.getStatusCode());
                        }
                        return response.bodyTo(ShownGym.class);
                    });
        } catch (RestClientException | OAuth2AuthorizationException | IllegalStateException e) {
            log.warn("Could not ask Organization for the page of a gym", e);
            throw ApiException.dependencyUnavailable("The page could not be read right now. Try again shortly.");
        }
        if (gym == null) {
            throw notShown();
        }
        return gym;
    }

    private static ApiException notShown() {
        return new ApiException(HttpStatus.NOT_FOUND, ErrorTypes.PAGE_NOT_FOUND, "Not found",
                "There is no page at this address.");
    }
}
