package com.virtue.people.security;

/**
 * The permission codes this service enforces, one per operation class
 * (contracts/README.md, "Who may perform each operation").
 *
 * <p>The catalog is platform-defined and owned by Auth (001 FR-227). The Virtue
 * document (section 07, p55) enumerates only {@code users.*} and
 * {@code clients.*}; the rest follow the same {@code module.action} pattern and
 * are confirmed against Auth's catalog in 004. A rename there is a configuration
 * change, not a code change.
 *
 * <p>{@code users.delete} and {@code clients.delete} may exist in that catalog.
 * Neither appears here, because no operation in this service deletes anything
 * (FR-007, FR-071).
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
