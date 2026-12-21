package com.virtue.people.security;

import java.security.KeyFactory;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.List;
import org.apache.catalina.connector.Connector;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;

/**
 * Two surfaces on two ports: staff tokens on the application port, a static
 * credential on the operator one.
 *
 * <p>Separate ports rather than a path prefix, so one misconfigured route cannot
 * put tenant provisioning on the internet.
 */
@Configuration
@EnableConfigurationProperties({JwtProperties.class, OperatorProperties.class})
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtProperties jwtProperties;
    private final OperatorProperties operatorProperties;

    public SecurityConfig(JwtProperties jwtProperties, OperatorProperties operatorProperties) {
        this.jwtProperties = jwtProperties;
        this.operatorProperties = operatorProperties;
    }

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> operatorConnector() {
        return factory -> {
            Connector connector = new Connector(TomcatServletWebServerFactory.DEFAULT_PROTOCOL);
            connector.setPort(operatorProperties.port());
            factory.addAdditionalConnectors(connector);
        };
    }

    @Bean
    @Order(1)
    public SecurityFilterChain operatorFilterChain(HttpSecurity http) throws Exception {
        int operatorPort = operatorProperties.port();
        return http
                .securityMatcher(request -> request.getLocalPort() == operatorPort)
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new OperatorAuthenticationFilter(operatorProperties.credential()),
                        UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth.anyRequest().hasRole("OPERATOR"))
                .build();
    }

    /**
     * The management port, on its own chain.
     *
     * <p>It is not published outside the trusted network, and nothing that scrapes
     * metrics or probes readiness carries a staff session token. Leaving it on the
     * application chain meant an orchestrator's probe answering 401, which reads
     * as "unhealthy" to everything that asks.
     */
    @Bean
    @Order(2)
    public SecurityFilterChain managementFilterChain(HttpSecurity http,
            @Value("${management.server.port:8182}") int managementPort) throws Exception {
        return http
                .securityMatcher(request -> request.getLocalPort() == managementPort)
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .build();
    }

    /**
     * Other services' calls, each verified as a service token from Auth.
     *
     * <p>Its own decoder, not a bean: Boot's resource server takes the single
     * {@link JwtDecoder} bean as the session decoder. Authorities come from the
     * token's {@code scope}, prefixed {@code SCOPE_} by Spring's default converter.
     */
    @Bean
    @Order(3)
    public SecurityFilterChain internalFilterChain(HttpSecurity http,
            InternalTenantFilter internalTenantFilter) throws Exception {
        NimbusJwtDecoder serviceTokens = decoder();
        serviceTokens.setJwtValidator(ServiceTokenValidators.serviceToken(jwtProperties.issuer()));
        return http
                .securityMatcher("/internal/v1/**")
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.POST, "/internal/v1/people/resolve-login")
                                .hasAuthority("SCOPE_people:resolve-login")
                        .requestMatchers(HttpMethod.GET, "/internal/v1/staff/*/active")
                                .hasAuthority("SCOPE_people:staff-active")
                        // Granted to Platform Subscription only.
                        .requestMatchers(HttpMethod.POST, "/internal/v1/tenants/*/owner")
                                .hasAuthority("SCOPE_people:owner-create")
                        // Granted to Auth (013 C35) and Scheduling (014, the address of a cancellation email).
                        .requestMatchers(HttpMethod.GET, "/internal/v1/clients/*/email")
                                .hasAuthority("SCOPE_people:client-email-read")
                        // Granted to Auth only (013 C36).
                        .requestMatchers(HttpMethod.PUT, "/internal/v1/clients/*/email")
                                .hasAuthority("SCOPE_people:client-email-set")
                        // Auth grants these to no caller yet.
                        .requestMatchers(HttpMethod.GET, "/internal/v1/clients/*/summary",
                                "/internal/v1/staff/*/summary")
                                .hasAuthority("SCOPE_people:person-summary")
                        .requestMatchers(HttpMethod.POST, "/internal/v1/people/summaries")
                                .hasAuthority("SCOPE_people:person-summaries")
                        // Granted to Reporting only.
                        .requestMatchers(HttpMethod.GET, "/internal/v1/clients", "/internal/v1/clients/counts")
                                .hasAuthority("SCOPE_people:clients-list")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(serviceTokens)))
                // After authorization, so a caller without a token is told 401
                // rather than which header it forgot.
                .addFilterAfter(internalTenantFilter, AuthorizationFilter.class)
                .build();
    }

    /**
     * A client's own routes (013). Only a client session reaches them, and they
     * take the client from the token alone, never from the path, query or body.
     * A staff session is refused here exactly as a client session is refused on
     * every other route.
     */
    @Bean
    @Order(4)
    public SecurityFilterChain clientFilterChain(HttpSecurity http,
            TenantAuthenticationFilter tenantFilter) throws Exception {
        NimbusJwtDecoder clientSessions = decoder();
        clientSessions.setJwtValidator(ServiceTokenValidators.clientSession());
        return http
                .securityMatcher("/api/v1/me/**")
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(clientSessions)))
                .addFilterAfter(tenantFilter, BearerTokenAuthenticationFilter.class)
                .build();
    }

    @Bean
    @Order(5)
    public SecurityFilterChain applicationFilterChain(HttpSecurity http,
            TenantAuthenticationFilter tenantFilter) throws Exception {
        return http
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.configurationSource(request -> {
                    CorsConfiguration configuration = new CorsConfiguration();
                    configuration.setAllowedOriginPatterns(List.of("*"));
                    configuration.setAllowedMethods(List.of("GET", "POST", "PATCH", "PUT", "OPTIONS"));
                    configuration.setAllowedHeaders(List.of("*"));
                    return configuration;
                }))
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/operator/**").denyAll()
                        .requestMatchers("/actuator/health/**").permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(authenticationConverter())))
                // After the bearer token is authenticated, not after the form
                // login filter, which a resource server chain does not contain:
                // anchoring there runs this before the token is verified and
                // leaves the tenant unset for every request.
                .addFilterAfter(tenantFilter, BearerTokenAuthenticationFilter.class)
                .build();
    }

    /** Verified locally, never by calling Auth, so an Auth outage cannot stop this service. */
    @Bean
    public JwtDecoder jwtDecoder() throws Exception {
        NimbusJwtDecoder sessions = decoder();
        sessions.setJwtValidator(ServiceTokenValidators.session());
        return sessions;
    }

    /** RS256 against Auth's key set, or the configured key in tests; validators are the caller's. */
    private NimbusJwtDecoder decoder() throws Exception {
        String jwksUri = jwtProperties.jwksUri();
        if (jwksUri != null && !jwksUri.isBlank()) {
            return NimbusJwtDecoder.withJwkSetUri(jwksUri).validateType(false).build();
        }
        String publicKey = jwtProperties.publicKey();
        if (publicKey == null || publicKey.isBlank()) {
            // Fail at startup rather than accept unverifiable tokens later.
            throw new IllegalStateException(
                    "No token verification key configured: set virtue.security.jwt.jwks-uri "
                            + "or virtue.security.jwt.public-key");
        }
        byte[] decoded = Base64.getDecoder().decode(publicKey
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replaceAll("\s", ""));
        RSAPublicKey key = (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(decoded));
        return NimbusJwtDecoder.withPublicKey(key).validateType(false).build();
    }

    private JwtAuthenticationConverter authenticationConverter() {
        JwtGrantedAuthoritiesConverter authorities = new JwtGrantedAuthoritiesConverter();
        authorities.setAuthoritiesClaimName(TokenClaims.PERMISSIONS);
        authorities.setAuthorityPrefix("");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(authorities);
        return converter;
    }
}
