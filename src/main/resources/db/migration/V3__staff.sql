-- The employee role a person plays in this gym.
--
-- main_branch_id crosses into the Organization Service and therefore carries NO
-- foreign key (Constitution IV): a cross-service constraint would couple the two
-- schemas and leave neither deployable alone. It is validated through contract
-- C5 when it is assigned, and never re-validated afterwards (FR-034).

CREATE TABLE staff (
    id             uuid        PRIMARY KEY,
    tenant_id      uuid        NOT NULL,
    user_id        uuid        NOT NULL REFERENCES users (id),
    position_id    uuid        NOT NULL REFERENCES positions (id),
    main_branch_id uuid,
    hire_date      date,
    status         varchar(20) NOT NULL,
    created_at     timestamptz NOT NULL,
    updated_at     timestamptz NOT NULL,

    CONSTRAINT staff_status_check CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

-- At most one employee profile per person (FR-005). users is tenant-scoped, so
-- this is per tenant by construction.
CREATE UNIQUE INDEX staff_user_key ON staff (user_id);

-- The branch index serves clarification C1's menu: "who is still assigned to the
-- branch we just closed" (FR-037). Without it that query scans the whole gym.
CREATE INDEX staff_tenant_branch_idx ON staff (tenant_id, main_branch_id);
CREATE INDEX staff_tenant_status_idx ON staff (tenant_id, status);
CREATE INDEX staff_tenant_position_idx ON staff (tenant_id, position_id);

ALTER TABLE staff ENABLE ROW LEVEL SECURITY;
ALTER TABLE staff FORCE  ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON staff
    USING      (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid);
