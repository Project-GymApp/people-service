package com.virtue.people.security;

/** Claim names in the access token Auth issues. */
public final class TokenClaims {

    public static final String TENANT = "tenant";
    public static final String STAFF = "staff";
    public static final String PERMISSIONS = "perms";

    private TokenClaims() {
    }
}
