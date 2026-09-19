-- Clarification C2, enforced where it cannot be forgotten.
--
-- The rule: deactivating a person deactivates both profiles, and NO PROFILE MAY
-- BE ACTIVE UNDER AN INACTIVE PERSON (spec FR-009).
--
-- This is a security property, not tidiness. Contract C1 (resolve login
-- identity) reports only the employee profile's status, and Auth trusts it to
-- decide whether someone may sign in. An employee profile left active under a
-- deactivated person is therefore a sign-in bypass — and one that every
-- functional test in this service would pass.
--
-- A CHECK constraint cannot read another table, so the invariant lives in a
-- trigger. DEFERRABLE INITIALLY DEFERRED because deactivating a person and their
-- profiles is one transaction: an immediate trigger would make statement order
-- load-bearing, failing a transaction that ends perfectly consistent merely
-- because the person was written first. Deferred triggers check at commit.
--
-- The rule is also stated in domain/person (Constitution VI). This is the
-- backstop for the path nobody remembered, not the home of the rule.

CREATE FUNCTION assert_profile_person_consistent() RETURNS trigger AS $$
DECLARE
    person_id     uuid;
    person_status text;
    active_count  integer;
BEGIN
    IF TG_TABLE_NAME = 'users' THEN
        person_id := NEW.id;
    ELSE
        person_id := NEW.user_id;
    END IF;

    SELECT status INTO person_status FROM users WHERE id = person_id;

    -- Absent means the row is not visible or not there; the foreign keys and the
    -- policies have already had their say, and nothing here can add to it.
    IF person_status IS NULL OR person_status = 'ACTIVE' THEN
        RETURN NULL;
    END IF;

    SELECT count(*) INTO active_count FROM (
        SELECT 1 FROM clients WHERE user_id = person_id AND status = 'ACTIVE'
        UNION ALL
        SELECT 1 FROM staff   WHERE user_id = person_id AND status = 'ACTIVE'
    ) AS active_profiles;

    IF active_count > 0 THEN
        RAISE EXCEPTION
            'active profile under an inactive person (spec FR-009, clarification C2)'
            USING ERRCODE = 'integrity_constraint_violation';
    END IF;

    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

-- One trigger per table, because either side of the relationship can break it:
-- deactivating the person with a profile still active, or activating a profile
-- under a person who is not.
CREATE CONSTRAINT TRIGGER users_person_status_consistent
    AFTER INSERT OR UPDATE ON users
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION assert_profile_person_consistent();

CREATE CONSTRAINT TRIGGER clients_person_status_consistent
    AFTER INSERT OR UPDATE ON clients
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION assert_profile_person_consistent();

CREATE CONSTRAINT TRIGGER staff_person_status_consistent
    AFTER INSERT OR UPDATE ON staff
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION assert_profile_person_consistent();
