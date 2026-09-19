package com.virtue.people.security;

/** Claim names in the access token Auth issues (001 contracts/tokens.md). */
public final class TokenClaims {

    public static final String TENANT = "tenant";
    public static final String STAFF = "staff";
    public static final String PERMISSIONS = "perms";

    private TokenClaims() {
    }
}
