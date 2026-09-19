# What the second service added to the isolation pattern

Input to the extraction decision at Auth (004). Research R-001 deferred a shared
library until three examples existed, on the grounds that an abstraction shaped
by two callers is mostly shaped by whichever was written first. These are the
notes from the second.

Read
[`organization-service/docs/isolation-pattern.md`](../../organization-service/docs/isolation-pattern.md)
first — everything there was copied here unchanged and worked.

## Copied without a single change

The five pieces and the six tests, verbatim apart from package names:

- table and policy in one migration, `ENABLE` + `FORCE`, `USING` and `WITH CHECK`
- the restricted application role with no `BYPASSRLS` and no `DELETE`
- `TenantScopedDataSource`, applying the scope lazily before the first statement
- tenant from the verified token, in a filter anchored after
  `BearerTokenAuthenticationFilter`
- `TenantScope.adopt` for work that has no session

Nothing about them needed adjusting for a service with six tables instead of
three. That is the strongest evidence so far that they are the right seams.

## Three things this service had to add

### 1. Unique indexes must be led by `tenant_id`

Not a variation on the pattern — a hole in it that 002 never hit, because
nothing in 002 was unique per tenant on a value a *person* supplies.

A unique index is checked against every row in the table, including rows the
policy hides. So a global index on `lower(email)` refuses a registration in gym B
because gym A holds that address, and the refusal itself discloses a person in
another gym. Row-level security does not help: the index is below it.

```sql
CREATE UNIQUE INDEX users_tenant_email_key
    ON users (tenant_id, lower(email)) WHERE email IS NOT NULL;
```

`UniquenessAcrossTenantsTest` registers the same email and document in two gyms
and requires both to succeed. **Any service with a per-tenant unique business key
needs this test**, and Auth will: role names are unique per tenant.

The partial predicate matters too. Both columns are optional, and without
`WHERE ... IS NOT NULL` a gym could register exactly one person with no email.

### 2. A cross-table invariant needs a deferred constraint trigger

`CHECK` cannot read another table, and application-only enforcement fails
silently. Clarification C2 — no profile active under an inactive person — is a
security property here: contract C1 reports only the employee profile's status,
so a stale active profile is a sign-in bypass.

Deferred rather than immediate, so the domain can write in whichever order reads
best; an immediate trigger would fail a transaction that ends perfectly
consistent merely because the person was written before the profiles.

`PersonStatusInvariantTest` attempts the bypass over raw JDBC as the application
role. Auth has the same shape of problem — a credential must not exist for a
person with no employee profile — and will want the same mechanism.

### 3. Internal contracts must carry their tenant explicitly

Not isolation machinery exactly, but the same failure mode. The contracts as 001
wrote them named no tenant, while their own text said they return "not found or
not in this tenant". Callers have no session to forward: Auth resolves a login
identifier before a session exists, and Organization confirms an employee during
provisioning.

`InternalTenantFilter` requires `X-Virtue-Tenant-Id` on every internal route and
refuses without it — never defaults, because a default is an unscoped read with
extra steps. 002's `PeopleClient` was amended to send it, and 001's contract
document now records why.

**Auth will hit this immediately**: every one of its calls arrives without a
session by definition.

## For the extraction decision

What looks genuinely common after two services:

| Piece | Same in both? | Note |
|---|---|---|
| `TenantScopedDataSource` | identical | the strongest extraction candidate |
| `TenantContext` / token filter | identical | trivial, but identical |
| `TenantScope.adopt` | identical | |
| Outbox writer, relay, `DomainEvent` | identical apart from the exchange name | |
| Problem-details error shape, paging | identical | |
| Migration conventions | convention, not code | a checklist, or a test like `SchemaAuditTest` |
| `SchemaAuditTest`, `DatabaseRoleTest`, RLS tests | identical in intent, different table lists | extract as a base class taking the table list |

What is **not** common, and should not be extracted:

- the tenant-led unique index rule — a convention plus a per-service test, since
  the columns differ
- the status triggers — this service's own invariant
- `InternalTenantFilter`'s allowlist — each service's pre-auth routes differ

If Auth copies these again without change, that is three examples and the seams
are known. The one thing to avoid is extracting before then and discovering the
third service needs a fourth shape.
