-- A person known to one gym.
--
-- This table holds NO CREDENTIAL MATERIAL OF ANY KIND: no password, no hash, no
-- reset secret, no failed-attempt counter, no last-sign-in timestamp (spec
-- FR-004, 001 FR-284). The source ERD carried password_hash and last_login_at
-- here; they belong to the Auth Service, and NoCredentialMaterialTest fails the
-- build if a migration ever reintroduces one.
--
-- Table and policy live in this same file. A tenant-scoped table that exists
-- without its policy is a cross-tenant leak, and splitting them across
-- migrations makes that state representable.

CREATE TABLE users (
    id              uuid         PRIMARY KEY,
    tenant_id       uuid         NOT NULL,
    document_type   varchar(20),
    document_number varchar(50),
    first_name      varchar(100) NOT NULL,
    last_name       varchar(100) NOT NULL,
    birth_date      date,
    gender          varchar(20),
    email           varchar(320),
    phone           varchar(40),
    address         varchar(300),
    city            varchar(120),
    status          varchar(20)  NOT NULL,
    created_at      timestamptz  NOT NULL,
    updated_at      timestamptz  NOT NULL,

    CONSTRAINT users_status_check CHECK (status IN ('ACTIVE', 'INACTIVE')),
    -- A document is a type and a number, or neither. Half a document identifies
    -- nobody and would sit outside the uniqueness index.
    CONSTRAINT users_document_pair_check CHECK (
        (document_type IS NULL AND document_number IS NULL)
        OR (document_type IS NOT NULL AND document_number IS NOT NULL))
);

-- ---------------------------------------------------------------------------
-- Uniqueness is PER TENANT, and tenant_id leads every unique index.
--
-- This is the one place row-level security does not protect the service by
-- itself: a unique index is checked against every row in the table, including
-- rows the current tenant's policy hides. A global index on lower(email) would
-- refuse a registration in gym B because gym A already holds that address, the
-- refusal itself disclosing a person in another gym (FR-063, SC-003) — which no
-- single-tenant test would ever catch.
--
-- lower(email) because email is the sign-in identifier (001 contract C1): two
-- people differing only in case would be an account-confusion defect in the one
-- field the platform authenticates against.
--
-- The partial predicates matter too. Both columns are optional in the source
-- model, and without them every person with no email would collide in the index
-- instead of being allowed by the domain.
-- ---------------------------------------------------------------------------
CREATE UNIQUE INDEX users_tenant_email_key
    ON users (tenant_id, lower(email)) WHERE email IS NOT NULL;

CREATE UNIQUE INDEX users_tenant_document_key
    ON users (tenant_id, document_type, document_number) WHERE document_number IS NOT NULL;

CREATE INDEX users_tenant_name_idx ON users (tenant_id, lower(last_name), lower(first_name));
CREATE INDEX users_tenant_status_idx ON users (tenant_id, status);

-- ---------------------------------------------------------------------------
-- Row-level security
--
-- FORCE applies the policy to the table owner too. NULLIF(..., '') matters more
-- than it looks: after a transaction that used SET LOCAL, PostgreSQL reverts a
-- custom setting to the empty string rather than null, so a pooled connection
-- carries '' into whatever borrows it next. Without NULLIF the cast raises
-- "invalid input syntax for type uuid" and an unscoped read becomes a confusing
-- 500 instead of an empty list.
--
-- WITH CHECK is what stops one tenant WRITING a row into another. A USING-only
-- policy protects reads and leaves writes open.
-- ---------------------------------------------------------------------------
ALTER TABLE users ENABLE ROW LEVEL SECURITY;
ALTER TABLE users FORCE  ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON users
    USING      (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid);
