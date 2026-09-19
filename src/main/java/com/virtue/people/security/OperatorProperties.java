package com.virtue.people.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param port distinct from the application's, so "not publicly exposed" is an
 *     infrastructure decision rather than a configuration one
 */
@ConfigurationProperties(prefix = "virtue.operator")
public record OperatorProperties(int port, String credential) {
}
