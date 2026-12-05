package com.virtue.people.security;

/**
 * The permission codes this service enforces, one per operation class.
 *
 * <p>The catalog is platform-defined and owned by Auth, every code in its
 * {@code module.action} pattern. A rename there is a configuration change, not a
 * code change.
 *
 * <p>{@code users.delete} and {@code clients.delete} may exist in that catalog.
 * Neither appears here, because no operation in this service deletes anything.
 */
public final class Permissions {

    public static final String USERS_READ = "users.read";
    public static final String USERS_UPDATE = "users.update";
    public static final String CLIENTS_CREATE = "clients.create";
    public static final String CLIENTS_READ = "clients.read";
    public static final String CLIENTS_UPDATE = "clients.update";
    public static final String STAFF_CREATE = "staff.create";
    public static final String STAFF_READ = "staff.read";
    public static final String STAFF_UPDATE = "staff.update";
    public static final String POSITIONS_READ = "positions.read";
    public static final String POSITIONS_WRITE = "positions.write";
    public static final String FIELDS_READ = "user_fields.read";
    public static final String FIELDS_WRITE = "user_fields.write";

    private Permissions() {
    }
}
