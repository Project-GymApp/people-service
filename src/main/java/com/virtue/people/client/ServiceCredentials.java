package com.virtue.people.client;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.ClientCredentialsOAuth2AuthorizedClientProvider;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.endpoint.NimbusJwtClientAuthenticationParametersConverter;
import org.springframework.security.oauth2.client.endpoint.OAuth2ClientCredentialsGrantRequest;
import org.springframework.security.oauth2.client.endpoint.RestClientClientCredentialsTokenResponseClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;

@Component
public class ServiceCredentials {

    private static final Logger log = LoggerFactory.getLogger(ServiceCredentials.class);

    private static final String ORGANIZATION = "organization";
    private static final String ORGANIZATION_SCOPE = "organization:public-page";

    private final String clientId;
    private final OAuth2AuthorizedClientManager manager;

    public ServiceCredentials(
            @Value("${virtue.service-credentials.client-id:people}") String clientId,
            @Value("${virtue.service-credentials.key-id:}") String keyId,
            @Value("${virtue.service-credentials.private-key:}") String privateKey,
            @Value("${virtue.service-credentials.token-uri}") String tokenUri,
            @Value("${virtue.service-credentials.timeout:2s}") Duration timeout) throws Exception {
        this.clientId = clientId;
        if (privateKey.isBlank() || keyId.isBlank()) {
            log.warn("No service key configured (virtue.service-credentials.private-key, key-id): "
                    + "calls to other services' internal contracts will be refused");
            this.manager = null;
            return;
        }
        JWK key = rsaKey(keyId, privateKey);

        ClientRegistration organization = ClientRegistration.withRegistrationId(ORGANIZATION)
                .clientId(clientId)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .clientAuthenticationMethod(ClientAuthenticationMethod.PRIVATE_KEY_JWT)
                .scope(ORGANIZATION_SCOPE)
                .tokenUri(tokenUri)
                .build();

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(timeout);
        requestFactory.setReadTimeout(timeout);
        RestClientClientCredentialsTokenResponseClient tokens =
                new RestClientClientCredentialsTokenResponseClient();
        tokens.setRestClient(RestClient.builder()
                .requestFactory(requestFactory)
                .messageConverters(converters -> {
                    converters.clear();
                    converters.add(new FormHttpMessageConverter());
                    converters.add(new OAuth2AccessTokenResponseHttpMessageConverter());
                })
                .defaultStatusHandler(new OAuth2ErrorResponseErrorHandler())
                .build());
        tokens.addParametersConverter(
                new NimbusJwtClientAuthenticationParametersConverter<>(registration -> key));
        tokens.addParametersConverter(ServiceCredentials::audience);

        ClientCredentialsOAuth2AuthorizedClientProvider provider =
                new ClientCredentialsOAuth2AuthorizedClientProvider();
        provider.setAccessTokenResponseClient(tokens);

        InMemoryClientRegistrationRepository registrations =
                new InMemoryClientRegistrationRepository(organization);
        AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
                new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations,
                        new InMemoryOAuth2AuthorizedClientService(registrations));
        manager.setAuthorizedClientProvider(provider);
        this.manager = manager;
    }

    public String forOrganization() {
        if (manager == null) {
            throw new IllegalStateException("No service key configured");
        }
        OAuth2AuthorizedClient client = manager.authorize(OAuth2AuthorizeRequest
                .withClientRegistrationId(ORGANIZATION).principal(clientId).build());
        if (client == null) {
            throw new IllegalStateException("Auth issued no token");
        }
        return client.getAccessToken().getTokenValue();
    }

    private static LinkedMultiValueMap<String, String> audience(
            OAuth2ClientCredentialsGrantRequest request) {
        LinkedMultiValueMap<String, String> parameters = new LinkedMultiValueMap<>();
        parameters.add("audience", request.getClientRegistration().getRegistrationId());
        return parameters;
    }

    private static JWK rsaKey(String keyId, String privateKey) throws Exception {
        byte[] der = Base64.getDecoder().decode(privateKey
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", ""));
        KeyFactory rsa = KeyFactory.getInstance("RSA");
        RSAPrivateCrtKey priv = (RSAPrivateCrtKey) rsa.generatePrivate(new PKCS8EncodedKeySpec(der));
        RSAPublicKey pub = (RSAPublicKey) rsa.generatePublic(
                new RSAPublicKeySpec(priv.getModulus(), priv.getPublicExponent()));
        return new RSAKey.Builder(pub).privateKey(priv).keyID(keyId)
                .keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.RS256).build();
    }
}
