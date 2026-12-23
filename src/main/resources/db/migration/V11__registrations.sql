CREATE TABLE registrations (
    id                  uuid         PRIMARY KEY,
    tenant_id           uuid         NOT NULL,
    gym_name            varchar(200) NOT NULL,
    gym_slug            varchar(40)  NOT NULL,
    state               varchar(9)   NOT NULL,
    email               varchar(320),
    first_name          varchar(100),
    last_name           varchar(100),
    document_type       varchar(20),
    document_number     varchar(50),
    birth_date          date,
    phone               varchar(40),
    fields              jsonb,
    plan_id             uuid,
    branch_id           uuid,
    privacy_version     varchar(20)  NOT NULL,
    privacy_accepted_at timestamptz  NOT NULL,
    link_hash           char(64)     NOT NULL,
    correction_hash     char(64),
    client_id           uuid         REFERENCES clients (id),
    confirmed_at        timestamptz,
    expires_at          timestamptz  NOT NULL,
    created_at          timestamptz  NOT NULL,
    CONSTRAINT registrations_state_check CHECK (state IN ('PENDING', 'CONFIRMED')),
    CONSTRAINT registrations_pending_check CHECK (state <> 'PENDING' OR (
        num_nulls(email, first_name, last_name, document_type, document_number, birth_date, phone,
                  correction_hash) = 0
        AND num_nonnulls(client_id, confirmed_at) = 0)),
    CONSTRAINT registrations_confirmed_check CHECK (state <> 'CONFIRMED' OR (
        num_nonnulls(email, first_name, last_name, document_type, document_number, birth_date, phone,
                     fields, correction_hash) = 0
        AND num_nulls(client_id, confirmed_at) = 0))
);

CREATE UNIQUE INDEX registrations_link_key ON registrations (link_hash);
CREATE UNIQUE INDEX registrations_correction_key ON registrations (correction_hash);
CREATE UNIQUE INDEX registrations_waiting_key ON registrations (tenant_id, lower(email))
    WHERE state = 'PENDING';

ALTER TABLE registrations ENABLE ROW LEVEL SECURITY;
ALTER TABLE registrations FORCE  ROW LEVEL SECURITY;

CREATE POLICY tenant_isolation ON registrations
    USING      (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid)
    WITH CHECK (tenant_id = NULLIF(current_setting('virtue.tenant_id', true), '')::uuid);

CREATE TABLE registration_schedule (
    registration_id uuid        PRIMARY KEY,
    tenant_id       uuid        NOT NULL,
    expires_at      timestamptz NOT NULL
);

CREATE INDEX registration_schedule_expires_idx ON registration_schedule (expires_at);

CREATE TABLE registration_messages (
    id          uuid        PRIMARY KEY,
    source_hash char(64)    NOT NULL,
    email_hash  char(64)    NOT NULL,
    tenant_id   uuid        NOT NULL,
    created_at  timestamptz NOT NULL
);

CREATE INDEX registration_messages_source_idx ON registration_messages (source_hash, created_at);
CREATE INDEX registration_messages_email_idx ON registration_messages (email_hash, created_at);
CREATE INDEX registration_messages_tenant_idx ON registration_messages (tenant_id, created_at);
CREATE INDEX registration_messages_created_idx ON registration_messages (created_at);

ALTER TABLE clients
    ADD COLUMN registered_by                varchar(5)  NOT NULL DEFAULT 'STAFF',
    ADD COLUMN privacy_version              varchar(20),
    ADD COLUMN privacy_accepted_at          timestamptz,
    ADD COLUMN document_checked_at          timestamptz,
    ADD COLUMN document_checked_by_staff_id uuid,
    ADD COLUMN document_match_user_id       uuid REFERENCES users (id),
    ADD COLUMN enrolled_at                  timestamptz,
    ADD CONSTRAINT clients_registered_by_check CHECK (registered_by IN ('STAFF', 'SELF')),
    ADD CONSTRAINT clients_privacy_check CHECK (
        registered_by <> 'SELF' OR num_nulls(privacy_version, privacy_accepted_at) = 0),
    ADD CONSTRAINT clients_document_checked_check CHECK (
        num_nulls(document_checked_at, document_checked_by_staff_id) IN (0, 2));

CREATE INDEX clients_awaiting_enrollment_idx ON clients (tenant_id, created_at DESC)
    WHERE registered_by = 'SELF' AND enrolled_at IS NULL AND status = 'ACTIVE';

ALTER TABLE outbox
    ALTER COLUMN payload DROP NOT NULL,
    ADD COLUMN kind              varchar(8) NOT NULL DEFAULT 'EVENT',
    ADD COLUMN payload_encrypted bytea,
    ADD COLUMN iv                bytea,
    ADD COLUMN auth_tag          bytea,
    ADD COLUMN expires_at        timestamptz,
    ADD CONSTRAINT outbox_kind_check CHECK (
        (kind = 'EVENT' AND payload IS NOT NULL
            AND num_nonnulls(payload_encrypted, iv, auth_tag, expires_at) = 0)
        OR (kind = 'DELIVERY' AND payload IS NULL AND expires_at IS NOT NULL
            AND num_nulls(payload_encrypted, iv, auth_tag) IN (0, 3)));

GRANT SELECT, INSERT, UPDATE, DELETE ON registrations         TO ${appRole};
GRANT SELECT, INSERT, DELETE         ON registration_schedule TO ${appRole};
GRANT SELECT, INSERT, DELETE         ON registration_messages TO ${appRole};
