-- The restricted application role.
--
-- Row-level security is only unbypassable when the connecting role is:
--   * NOT the table owner  (FORCE covers this, but defence in depth),
--   * NOT a superuser,
--   * WITHOUT the BYPASSRLS attribute.
--
-- Granting BYPASSRLS to this role at any point silently removes every isolation
-- guarantee in the service and breaks no functional test. It must never be
-- granted, and DatabaseRoleTest asserts its absence because nothing else would
-- notice.
--
-- No DELETE grant is issued on any business table. Constitution VII forbids
-- destroying history; withholding the privilege makes deletion unrepresentable
-- rather than merely discouraged, and a stray delete fails at the database.
--
-- Note on passwords: this creates the role only if it does not already exist,
-- and never resets the password of one that does. That is deliberate — a
-- migration must not overwrite a production credential — but it surprises
-- anyone reusing a database volume with a new password.

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${appRole}') THEN
        EXECUTE format('CREATE ROLE %I LOGIN PASSWORD %L', '${appRole}', '${appPassword}');
    END IF;
END
$$;

-- Explicitly strip the attributes that would defeat the policies, in case the
-- role already existed with them.
ALTER ROLE ${appRole} NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE;

DO $$
BEGIN
    EXECUTE format('GRANT CONNECT ON DATABASE %I TO %I', current_database(), '${appRole}');
END
$$;

GRANT USAGE ON SCHEMA public TO ${appRole};

GRANT SELECT, INSERT, UPDATE ON users             TO ${appRole};
GRANT SELECT, INSERT, UPDATE ON positions         TO ${appRole};
GRANT SELECT, INSERT, UPDATE ON staff             TO ${appRole};
GRANT SELECT, INSERT, UPDATE ON clients           TO ${appRole};
GRANT SELECT, INSERT, UPDATE ON user_fields       TO ${appRole};
GRANT SELECT, INSERT, UPDATE ON user_field_values TO ${appRole};

-- The outbox is the one table the application may clear: the relay marks rows
-- published by UPDATE, and a future retention job prunes them. Still no DELETE
-- on business data.
GRANT SELECT, INSERT, UPDATE ON outbox TO ${appRole};

-- Flyway's own history table, so the application can report schema state.
GRANT SELECT ON flyway_schema_history TO ${appRole};
