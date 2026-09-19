-- A field the gym adds to the person record, so it can record what Virtue does
-- not ship without a schema change per gym (Virtue document section 07, p41).
--
-- The type set is FIXED and small (research R-007). Without it, "tipo de dato"
-- is a label and every value is unvalidated free text; with it, a value can be
-- checked on write. Dynamic columns per tenant were rejected outright: that is a
-- migration per gym and an unbounded schema.

CREATE TABLE user_fields (
    id            uuid         PRIMARY KEY,
    tenant_id     uuid         NOT NULL,
    name          varchar(60)  NOT NULL,
    label         varchar(100) NOT NULL,
    type          varchar(20)  NOT NULL,
    options       jsonb,
    required      boolean      NOT NULL,
    visible       boolean      NOT NULL,
    editable      boolean      NOT NULL,
    display_order integer,
    status        varchar(20)  NOT NULL,
    created_at    timestamptz  NOT NULL,
    updated_at    timestamptz  NOT NULL,

    CONSTRAINT user_fields_status_check CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT user_fields_type_check CHECK (
        type IN ('TEXT', 'NUMBER', 'DATE', 'BOOLEAN', 'SINGLE_CHOICE')),
    -- Options belong to SINGLE_CHOICE and to nothing else: a choice field
    -- without them can never be answered, and options on a date field are noise
    -- that some later reader would try to honour.
    CONSTRAINT user_fields_options_check CHECK (
        (type = 'SINGLE_CHOICE' AND options IS NOT NULL)
        OR (type <> 'SINGLE_CHOICE' AND options IS NULL))
);

-- The internal name is the stable handle a form binds to, so it is unique per
-- gym and compared without case (FR-040).
CREATE UNIQUE INDEX user_fields_tenant_name_key ON user_fields (tenant_id, lower(name));

CREATE INDEX user_fields_tenant_order_idx ON user_fields (tenant_id, display_order);

ALTER TABLE user_fields ENABLE ROW LEVEL SECURITY;
ALTER TABLE user_fields FORCE  ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON user_fields
    USING      (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid);
