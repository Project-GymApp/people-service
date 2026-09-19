-- Searching by name was scanning.
--
-- V1 indexed (tenant_id, lower(last_name), lower(first_name)), which serves a
-- surname prefix. But the front desk searches one box against both names, so the
-- query is an OR across them — and the first-name half had no index of its own,
-- leaving the planner a nested loop over every person in the gym joined to every
-- client. At ten thousand members that measured 33 seconds against a budget of
-- three (spec SC-005).
--
-- With both halves indexed, PostgreSQL can combine them and the OR stops being a
-- reason to scan.

CREATE INDEX users_tenant_first_name_idx ON users (tenant_id, lower(first_name));

-- The join side: clients are reached by user_id, and the unique index on it
-- serves lookups, but the planner also walks clients for this gym in id order to
-- page. This is the covering shape for that walk.
CREATE INDEX clients_tenant_id_idx ON clients (tenant_id, id);
