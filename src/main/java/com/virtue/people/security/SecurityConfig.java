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

    @Bean
    @Order(3)
    public SecurityFilterChain publicFilterChain(HttpSecurity http, SourceAddress address,
            @Value("${virtue.public.requests-per-source-hour}") int requestsPerHour) throws Exception {
        return http
                .securityMatcher("/public/v1/**")
                .csrf(csrf -> csrf.disable())
                .cors(cors -> cors.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new PublicLimitFilter(address, requestsPerHour), AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/public/v1/gyms/*/registration").permitAll()
                        .requestMatchers(HttpMethod.POST, "/public/v1/gyms/*/registrations",
                                "/public/v1/registrations/correction").permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    @Bean
    @Order(4)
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
                        .requestMatchers(HttpMethod.POST, "/internal/v1/tenants/*/owner")
                                .hasAuthority("SCOPE_people:owner-create")
                        .requestMatchers(HttpMethod.GET, "/internal/v1/clients/*/email")
                                .hasAuthority("SCOPE_people:client-email-read")
                        .requestMatchers(HttpMethod.PUT, "/internal/v1/clients/*/email")
                                .hasAuthority("SCOPE_people:client-email-set")
                        .requestMatchers(HttpMethod.GET, "/internal/v1/clients/*/summary",
                                "/internal/v1/staff/*/summary")
                                .hasAuthority("SCOPE_people:person-summary")
                        .requestMatchers(HttpMethod.POST, "/internal/v1/people/summaries")
                                .hasAuthority("SCOPE_people:person-summaries")
                        .requestMatchers(HttpMethod.GET, "/internal/v1/clients", "/internal/v1/clients/counts")
                                .hasAuthority("SCOPE_people:clients-list")
                        .requestMatchers(HttpMethod.POST, "/internal/v1/registrations/resolve",
                                "/internal/v1/registrations/confirm")
                                .hasAuthority("SCOPE_people:registration-confirm")
                        .anyRequest().denyAll())
                .oauth2ResourceServer(oauth2 -> oauth2.jwt(jwt -> jwt.decoder(serviceTokens)))
                .addFilterAfter(internalTenantFilter, AuthorizationFilter.class)
                .build();
    }

    @Bean
    @Order(5)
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
    @Order(6)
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
                .addFilterAfter(tenantFilter, BearerTokenAuthenticationFilter.class)
                .build();
    }

    @Bean
    public JwtDecoder jwtDecoder() throws Exception {
        NimbusJwtDecoder sessions = decoder();
        sessions.setJwtValidator(ServiceTokenValidators.session());
        return sessions;
    }

    private NimbusJwtDecoder decoder() throws Exception {
        String jwksUri = jwtProperties.jwksUri();
        if (jwksUri != null && !jwksUri.isBlank()) {
            return NimbusJwtDecoder.withJwkSetUri(jwksUri).validateType(false).build();
        }
        String publicKey = jwtProperties.publicKey();
        if (publicKey == null || publicKey.isBlank()) {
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
