package com.virtue.people.security;

/** Claim names in the access token Auth issues. */
public final class TokenClaims {

    public static final String TENANT = "tenant";
    public static final String STAFF = "staff";
    /** A client session names its client here and carries neither {@code staff} nor {@code perms} (013). */
    public static final String CLIENT = "client";
    public static final String PERMISSIONS = "perms";

    private TokenClaims() {
    }
}
