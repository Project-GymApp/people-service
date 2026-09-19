-- A job title: trainer, receptionist, administrator.
--
-- A Position describes an organizational function and CONFERS NO SYSTEM
-- PERMISSION (spec FR-021, Constitution IX). Authorization is roles and
-- permissions, owned by the Auth Service; changing someone's job title changes
-- nothing about what they may do.

CREATE TABLE positions (
    id          uuid         PRIMARY KEY,
    tenant_id   uuid         NOT NULL,
    name        varchar(100) NOT NULL,
    description varchar(255),
    department  varchar(100),
    status      varchar(20)  NOT NULL,
    created_at  timestamptz  NOT NULL,
    updated_at  timestamptz  NOT NULL,

    CONSTRAINT positions_status_check CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

-- Unique within a tenant, unconstrained across tenants: two gyms may both have
-- an "Entrenador" (FR-022). Case-insensitive, so one gym cannot hold both
-- "Entrenador" and "entrenador" and leave its staff guessing which is which.
CREATE UNIQUE INDEX positions_tenant_name_key ON positions (tenant_id, lower(name));

ALTER TABLE positions ENABLE ROW LEVEL SECURITY;
ALTER TABLE positions FORCE  ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON positions
    USING      (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid);
