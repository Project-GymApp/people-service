# People Service

Every person a gym knows, and the roles they play there: gym member, employee,
or both. The authority for personal identity inside a tenant.

**It holds no credential material of any kind.** No password, no hash, no reset
secret, no last-sign-in timestamp. This service owns who a person *is*; the Auth
Service owns how they prove it. `NoCredentialMaterialTest` and an ArchUnit rule
fail the build if that ever stops being true.

Specification: [`specs/003-people-service`](../../specs/003-people-service) in
the Virtue SaaS repository.

## Running it

```bash
./mvnw spring-boot:run
```

Spring Boot's Docker Compose support starts PostgreSQL and RabbitMQ from
`compose.yaml`; Flyway creates each table with its row-level security policy and
the status triggers.

### Three ports

| Port | Serves | Who calls it |
|------|--------|--------------|
| 8082 | `/api/v1/**`, `/internal/v1/**`, `/public/v1/**` | gym staff through the gateway (session); other services on the private network (service token, 001 C21); anyone, for the three routes of a registration (017) |
| 9082 | `/operator/v1/**` | Virtue operations only, by static credential |
| 8182 | `/actuator/**` | orchestration and metrics |

8082 is not a free choice: `organization-service` already ships a client
defaulting to `http://people-service:8082`.

**Every `/internal/v1` call needs a service token** from Auth, for audience
`people` and the contract's scope (001 C21): C1 `people:resolve-login`, C4
`people:staff-active`, C2 `people:person-summary`, C3 `people:person-summaries`,
C39 and C40 `people:registration-confirm`. Tokens are verified locally against the
same JWKS as sessions; a session is refused there, and a service token on
`/api/v1`. This service calls only Organization: C5 forwards the staff member's
session, and C37, asked for whoever has none, uses a token of its own.

### Registering online

Someone sends the form of a gym whose page is on. Nobody is created: a row waits
24 hours and a message carries a link. Confirming it, through Auth, creates the
client or finds who already holds the address (017).

| Setting | |
|---|---|
| `OUTBOX_KEY` | required: 32 bytes in base64; seals the message that carries the link while it waits |
| `RATE_LIMIT_KEY` | required: 16 characters or more; addresses are counted by keyed hash, never in clear |
| `CLIENT_PRIVACY_VERSION` | required: the version of the text the page shows |
| `SERVICE_PRIVATE_KEY`, `SERVICE_KEY_ID`, `AUTH_TOKEN_URI` | this service's identity to Auth; without them registering answers `503` |
| `TRUSTED_PROXIES` | whose `X-Forwarded-For` is believed; `loopback` by default |
| `REGISTRATIONS_PER_SOURCE_HOUR`, `REGISTRATIONS_PER_EMAIL_HOUR`, `REGISTRATIONS_PER_GYM_HOUR` | 60, 5 and 300 |

It also listens to `billing.enrollment.completed`, to know who registered online
and was never enrolled. What it cannot read goes to
`people.billing.enrollment-completed.dlq`.

The operator port is separate rather than a path prefix so that "not publicly
exposed" is something infrastructure enforces, not something configuration
promises. It refuses any staff session token, whatever permissions it carries.

## Two database roles, and why it matters

| Role | Rights |
|------|--------|
| `virtue_people_owner` | owns the tables, runs Flyway |
| `virtue_people_app` | `SELECT`/`INSERT`/`UPDATE`. **Not** owner, **not** superuser, **no** `BYPASSRLS`, **no** `DELETE` but on `registrations`, `registration_schedule` and `registration_messages` |

**Granting `BYPASSRLS` to the application role removes every isolation guarantee
in this service and breaks no functional test.** `DatabaseRoleTest` asserts its
absence because nothing else would notice.

Withholding `DELETE` makes Constitution VII structural: no person, profile or
event is ever destroyed (what nobody confirmed is not a record, and goes in a day), and a stray delete fails at the database rather than succeeding
quietly.

The migration creates the role only if it does not exist and never resets an
existing password — correct, so a migration cannot overwrite a production
credential, but surprising if you reuse a database volume with a new password.

## Two things this service needed that 002 did not

**Uniqueness is checked outside row-level security.** A unique index sees every
row in the table, including the ones the current tenant's policy hides. A global
index on `lower(email)` would refuse a registration in one gym because another
gym holds that address — disclosing a person through an error message. Every
unique index here is led by `tenant_id`, which makes the collision
unrepresentable rather than merely hidden.

**The person/profile status invariant is a security property.** Contract C1
reports only the employee profile's status, and Auth trusts it to decide who may
sign in, so an employee profile left active under a deactivated person is a
sign-in bypass — one every functional test would pass. Deferred constraint
triggers in `V7__person_status_invariant.sql` make it impossible at the database;
the rule is also stated in `domain/person`, where it can explain itself.

## Testing

```bash
./mvnw verify
```

PostgreSQL is required — row-level security, tenant-led unique indexes and
deferred constraint triggers have no in-memory equivalent, so there is nothing to
substitute.

If Testcontainers cannot reach your Docker (Docker Desktop 29 on Windows proxies
its named pipes in a way the client rejects), start a database yourself and name
it. Use a database of its own, never the local platform's on 5433: the suite creates the app role
with its own password and leaves events no broker took, and the platform's People then cannot
connect.

```bash
docker run -d --name virtue-people-test-db -e POSTGRES_DB=people -e POSTGRES_USER=virtue_people_owner -e POSTGRES_PASSWORD=owner_password -p 55436:5432 postgres:17-alpine
TEST_DB_URL="jdbc:postgresql://localhost:55436/people" TEST_DB_OWNER=virtue_people_owner TEST_DB_OWNER_PASSWORD=owner_password ./mvnw verify
```

The suite runs with **no** Auth, no Membership and Billing, no Audit and no
message broker. That is deliberate: this service must start and serve with
nothing else running, and only branch assignment degrades.

## Reasons the code does not show

The code carries no comments (constitution, Principle X). What a change here could break without noticing:

- **Calls to Organization happen before the transaction opens,** so no database lock is held across the network. They fail closed. A bulk move asks once.
- **A branch is validated when assigned and never again.** Closing a branch leaves its people where they are until the gym moves them.
- **Reactivating a person reactivates neither profile.** Someone returning as a member must not regain employment, and with it access.
- **A write with `If-Match` locks the row before comparing versions,** so no other write lands between the check and the change.
- **Resolving a login always answers `200`,** found or not, so it cannot be used to find accounts. Counting attempts belongs to Auth.
- **What other services see is built by hand** (`PeopleDirectory`), never a serialised entity: no document, contact, address, note or custom answer.
- **Searches read one row more than asked** to set the cursor; a second count would disagree under concurrent writes. They are always paged.
- **A null text parameter reaches PostgreSQL as `bytea`,** and `lower(bytea)` does not exist: callers lowercase before the query.
- **`InternalTenantFilter` writes its refusal itself.** `sendError` re-enters the security chain and would answer `401` instead of `400`.
- **`SET LOCAL` is applied just before a statement is created,** and `TenantScope` is only for provisioning, as in Organization.
- **The tenant and the actor come only from the verified token,** and the operator credential is compared in constant time.
- **The outbox drain leaves out rows that used up their attempts.** A full batch of them would stop every newer event. Messages with a link are tried until the link expires, and their content is emptied once sent.
- **Every address gets the same answer to a registration, after the same work** (`RegistrationEqualAnswersTest`). Only the message differs. The document is looked up when confirming, never when sending.
- **`registration_schedule` and `registration_messages` have no row-level security** because the eraser and the limits run over every gym. They hold identifiers, dates and hashes, never a person.
- **A correction code starts with the gym's id,** so the route needs no gym in its path; the whole code is what is kept as a hash.
- **Confirming repeats its answer for 15 minutes:** if Auth fails after the client exists, pressing again finishes.

## What it does not do

- **Issue or verify credentials.** Auth (004).
- **Assign roles or permissions.** Auth. A job title grants nothing, and
  `NoAuthorizationSurfaceTest` checks the live routing table to keep it that way.
- **Store membership, charge or payment history.** Membership and Billing owns
  it; a copy here would be a second source of truth.
- **Delete anyone.**
