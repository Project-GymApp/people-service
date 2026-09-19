-- The gym-member role a person plays in this gym.
--
-- A client may exist with no enrollment and no membership (FR-011, 001
-- Assumption 2). Nothing here references either: they belong to the Membership
-- and Billing Service, and this service never stores a copy of them (FR-015).

CREATE TABLE clients (
    id                      uuid        PRIMARY KEY,
    tenant_id               uuid        NOT NULL,
    user_id                 uuid        NOT NULL REFERENCES users (id),
    main_branch_id          uuid,
    registration_date       date        NOT NULL,
    emergency_contact_name  varchar(100),
    emergency_contact_phone varchar(40),
    notes                   text,
    status                  varchar(20) NOT NULL,
    created_at              timestamptz NOT NULL,
    updated_at              timestamptz NOT NULL,

    CONSTRAINT clients_status_check CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

-- At most one client profile per person (FR-005).
CREATE UNIQUE INDEX clients_user_key ON clients (user_id);

CREATE INDEX clients_tenant_branch_idx ON clients (tenant_id, main_branch_id);
CREATE INDEX clients_tenant_status_idx ON clients (tenant_id, status);

ALTER TABLE clients ENABLE ROW LEVEL SECURITY;
ALTER TABLE clients FORCE  ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON clients
    USING      (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid);
