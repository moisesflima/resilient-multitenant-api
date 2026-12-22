# ADR 001: Tenant Isolation Strategy

## Status
Accepted

## Context
We need to implement multi-tenancy for a B2B SaaS API where multiple customers (tenants) share the same infrastructure but must have completely isolated data access. The isolation must be enforced at both the gateway and service levels.

Options considered:
1. **Database per tenant** - Separate PostgreSQL instances/schemas
2. **Schema per tenant** - Shared database, separate schemas
3. **Column discriminator (shared schema)** - Single schema with `tenant_id` column
4. **Row-level security (RLS)** - PostgreSQL RLS policies

## Decision
We chose **column discriminator with application-level enforcement** for this POC.

### Implementation
- All tables include `tenant_id` column (NOT NULL)
- Unique constraints include `tenant_id` (e.g., `UNIQUE(tenant_id, email)`)
- Gateway extracts `tenant_id` from validated JWT and adds `X-Tenant-ID` header
- Services validate that all queries filter by `tenant_id`
- Repository methods require `tenantId` parameter
- Integration tests verify cross-tenant access returns 404/403

## Consequences

### Positive
- **Simple deployment**: Single database instance, standard tooling
- **Cost-effective**: No per-tenant infrastructure overhead
- **Easy querying**: Straightforward SQL with `tenant_id` filters
- **Operational simplicity**: Backups, migrations, monitoring on single DB
- **Scalable**: Can shard by `tenant_id` later if needed

### Negative
- **Application enforcement risk**: Bug in query could leak data (mitigated by tests)
- **Noisy neighbors**: Heavy tenant affects others (mitigated by rate limiting)
- **Schema changes affect all**: Migration complexity
- **RLS not used**: Database-level protection not leveraged

## When Other Strategies Would Be Better

| Strategy | Use Case |
|----------|----------|
| Database per tenant | Strict regulatory isolation, custom schemas per tenant |
| Schema per tenant | Moderate isolation needs, shared DB acceptable |
| RLS | Defense-in-depth, want DB-enforced isolation |

## Security Considerations
- JWT must contain `tenant_id` claim (validated at gateway)
- Services must NOT trust client-provided tenant headers
- All repository queries MUST include `tenant_id` filter
- Cross-tenant access attempts return 404 (not 403 to avoid enumeration)
- Rate limiting per tenant prevents noisy neighbor DoS

## Testing Strategy
- Unit tests: Repository methods with tenant filtering
- Integration tests: Cross-tenant access attempts
- Contract tests: API returns 404 for other tenant's resources
- Load tests: Verify rate limiting isolation

## References
- [Multi-tenancy Patterns - Microsoft](https://learn.microsoft.com/en-us/azure/architecture/guide/multitenant/identity)
- [PostgreSQL Row Level Security](https://www.postgresql.org/docs/current/ddl-rowsecurity.html)