-- What one person answered for one gym-defined field.
--
-- Stored as text with the type asserted on write (research R-007): a gym-defined
-- field is read back as a labelled string in a form, never joined, aggregated or
-- sorted on. The moment one needs to be, that is a product decision rather than
-- a storage one.
--
-- These values are personal data. They must never appear in a contract response,
-- an event payload, a log or a trace (FR-046) — which is why summaries are built
-- by projections and never by serializing an entity.

CREATE TABLE user_field_values (
    id            uuid        PRIMARY KEY,
    tenant_id     uuid        NOT NULL,
    user_id       uuid        NOT NULL REFERENCES users (id),
    user_field_id uuid        NOT NULL REFERENCES user_fields (id),
    value         text,
    created_at    timestamptz NOT NULL,
    updated_at    timestamptz NOT NULL
);

-- At most one value per person per field (FR-041). Recording a second replaces
-- the first rather than accumulating answers nobody can choose between.
CREATE UNIQUE INDEX user_field_values_key ON user_field_values (user_id, user_field_id);

ALTER TABLE user_field_values ENABLE ROW LEVEL SECURITY;
ALTER TABLE user_field_values FORCE  ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON user_field_values
    USING      (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid);
