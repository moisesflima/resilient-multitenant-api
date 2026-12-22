# Architecture Documentation

## C4 Context Diagram

```mermaid
C4Context
title System Context - Resilient Multi-Tenant API

Person(client, "Client App", "Consumes API with JWT")
System(gateway, "API Gateway", "Spring Cloud Gateway, multi-tenant, rate limiting, circuit breakers")
System(customerApi, "Customer API", "Tenant-scoped customer management")
System(pricingApi, "Pricing API", "Unstable pricing service for resilience demo")
System_Ext(keycloak, "Keycloak/OIDC", "JWT issuer (optional)")
System_Ext(redis, "Redis", "Rate limiter state")
System_Ext(postgres, "PostgreSQL", "Customer data")
System_Ext(prometheus, "Prometheus", "Metrics collection")
System_Ext(grafana, "Grafana", "Dashboards")

Rel(client, gateway, "HTTPS/JWT", "REST API")
Rel(gateway, customerApi, "HTTP + X-Tenant-ID", "Customer management")
Rel(gateway, pricingApi, "HTTP + X-Tenant-ID", "Pricing quotes")
Rel(gateway, redis, "Rate limiter", "Token bucket state")
Rel(customerApi, postgres, "JDBC", "Customer data")
Rel(gateway, prometheus, "Metrics", "Prometheus exposition")
Rel(customerApi, prometheus, "Metrics", "Prometheus exposition")
Rel(pricingApi, prometheus, "Metrics", "Prometheus exposition")
Rel(prometheus, grafana, "Queries", "Dashboard data")
```

## C4 Container Diagram

```mermaid
C4Container
title Container Diagram - Resilient Multi-Tenant API

Container_Boundary(gatewayBoundary, "API Gateway (Spring Cloud Gateway)") {
    Container(gatewayWeb, "Gateway Server", "Spring WebFlux", "Reactive HTTP server")
    Container(tenantFilter, "Tenant Context Filter", "GatewayFilter", "Extracts tenant_id from JWT")
    Container(rateLimitFilter, "Rate Limit Filter", "GatewayFilter + Resilience4j", "Token bucket per tenant")
    Container(circuitBreaker, "Circuit Breaker", "Resilience4j + Gateway", "Failure detection + fallback")
    Container(correlationFilter, "Correlation ID Filter", "GatewayFilter", "X-Correlation-ID propagation")
    Container(jwtAuth, "JWT Authentication", "ReactiveAuthenticationManager", "Validates JWT, extracts claims")
}

Container_Boundary(customerBoundary, "Customer API (Spring Boot MVC)") {
    Container(customerWeb, "REST Controller", "Spring WebMVC", "Customer CRUD endpoints")
    Container(customerService, "Customer Service", "Spring Service", "Business logic + tenant scoping")
    Container(customerRepo, "Customer Repository", "Spring Data JPA", "Tenant-scoped queries")
    Container(customerDb, "PostgreSQL", "Relational DB", "Customers table with tenant_id")
    Container(customerSecurity, "JWT Security", "Spring Security", "Role-based access control")
}

Container_Boundary(pricingBoundary, "Pricing API (Spring Boot MVC)") {
    Container(pricingWeb, "REST Controller", "Spring WebMVC", "Quote endpoints + failure modes")
    Container(pricingModes, "Failure Mode Controller", "Spring Service", "NORMAL/SLOW/ERROR/UNAVAILABLE")
}

Container(redis, "Redis", "In-memory Store", "Rate limiter token buckets")
Container(prometheus, "Prometheus", "Metrics DB", "Time-series metrics")
Container(grafana, "Grafana", "Visualization", "Dashboards")

Rel(gatewayWeb, tenantFilter, "Filter chain")
Rel(gatewayWeb, rateLimitFilter, "Filter chain")
Rel(gatewayWeb, circuitBreaker, "Filter chain")
Rel(gatewayWeb, correlationFilter, "Filter chain")
Rel(gatewayWeb, jwtAuth, "Authentication")
Rel(gatewayWeb, customerApi, "HTTP + X-Tenant-ID")
Rel(gatewayWeb, pricingApi, "HTTP + X-Tenant-ID")
Rel(gatewayWeb, redis, "Rate limiter state")
Rel(customerApi, customerDb, "JDBC")
Rel(customerApi, customerSecurity, "AuthZ")
Rel(gatewayWeb, prometheus, "Metrics export")
Rel(customerApi, prometheus, "Metrics export")
Rel(pricingApi, prometheus, "Metrics export")
Rel(prometheus, grafana, "Queries")
```

## Sequence Diagram: Successful Request Flow

```mermaid
sequenceDiagram
    participant Client
    participant Gateway
    participant JWT
    participant TenantFilter
    participant RateLimit
    participant CircuitBreaker
    participant CustomerAPI
    participant Redis

    Client->>Gateway: GET /api/customers + JWT
    Gateway->>JWT: Validate token
    JWT-->>Gateway: Claims {sub, tenant_id, roles}
    Gateway->>TenantFilter: Extract tenant_id
    TenantFilter->>TenantFilter: Validate tenant format
    TenantFilter-->>Gateway: Add X-Tenant-ID header
    Gateway->>RateLimit: Check token bucket
    RateLimit->>Redis: Acquire permission
    Redis-->>RateLimit: Permission granted/denied
    alt Rate limited
        RateLimit-->>Gateway: 429 Too Many Requests
        Gateway-->>Client: 429 + Retry-After
    else Allowed
        RateLimit-->>Gateway: Continue
        Gateway->>CircuitBreaker: Check state
        alt Circuit open
            CircuitBreaker-->>Gateway: Fallback response
            Gateway-->>Client: 503 + retryAfter
        else Circuit closed
            CircuitBreaker-->>Gateway: Forward request
            Gateway->>CustomerAPI: HTTP + X-Tenant-ID
            CustomerAPI->>CustomerAPI: Verify tenant isolation
            CustomerAPI->>CustomerDB: Query with tenant_id
            CustomerDB-->>CustomerAPI: Tenant data
            CustomerAPI-->>Gateway: Customer list
            Gateway-->>Client: 200 OK + X-Correlation-ID
        end
    end
```

## Sequence Diagram: Circuit Breaker Failure & Recovery

```mermaid
sequenceDiagram
    participant Client
    participant Gateway
    participant CircuitBreaker
    participant PricingAPI

    Note over Client,PricingAPI: Pricing API in ERROR mode

    loop 10 requests
        Client->>Gateway: GET /api/quotes/SKU-001
        Gateway->>CircuitBreaker: Forward
        CircuitBreaker->>PricingAPI: Request
        PricingAPI-->>CircuitBreaker: 500 Error
        CircuitBreaker->>CircuitBreaker: Record failure
    end

    CircuitBreaker->>CircuitBreaker: Failure rate > 50%
    CircuitBreaker->>CircuitBreaker: OPEN state

    Client->>Gateway: GET /api/quotes/SKU-001
    Gateway->>CircuitBreaker: Forward
    CircuitBreaker-->>Gateway: Fallback (503)
    Gateway-->>Client: 503 + retryAfter=30

    Note over CircuitBreaker: Wait 30s...

    CircuitBreaker->>CircuitBreaker: HALF-OPEN
    CircuitBreaker->>PricingAPI: Test request (3 permitted)
    PricingAPI-->>CircuitBreaker: 200 OK
    CircuitBreaker->>CircuitBreaker: CLOSED

    Client->>Gateway: GET /api/quotes/SKU-001
    Gateway->>CircuitBreaker: Forward
    CircuitBreaker->>PricingAPI: Request
    PricingAPI-->>CircuitBreaker: 200 OK
    CircuitBreaker-->>Gateway: Success
    Gateway-->>Client: 200 OK
```

## Key Design Decisions

### 1. Reactive Gateway (WebFlux) vs MVC
| Aspect | WebFlux (Chosen) | MVC |
|--------|------------------|-----|
| Concurrency | 10K+ connections, ~10 threads | 1 thread per request |
| Learning curve | Higher | Lower |
| Ecosystem | Spring-native reactive | Full Spring MVC |
| Debugging | More complex | Standard |

### 2. JWT at Gateway vs Service-level
- **Gateway validates**: Single validation point, adds `X-Tenant-ID` header
- **Services trust header**: Simpler service code, but requires network trust
- **Alternative**: Each service validates JWT independently (more secure, more overhead)

### 3. Rate Limiting: Gateway vs Service
- **Gateway**: Centralized, consistent, but single point of failure
- **Service**: Distributed, but duplicated logic
- **Hybrid**: Gateway for coarse-grained, service for fine-grained

### 4. Circuit Breaker: Gateway vs Client-side
- **Gateway (Chosen)**: Centralized, protects all clients, fallback at edge
- **Client-side (Resilience4j/Feign)**: Per-client tuning, but duplicated config

### 5. Database per Service vs Shared
- **Separate DBs (Chosen)**: True service isolation, independent scaling
- **Shared DB**: Simpler ops, but coupling risk

## Observability

### Metrics (Prometheus)
| Metric | Description |
|--------|-------------|
| `http_server_requests_seconds_count` | Request rate by service/uri/status |
| `http_server_requests_seconds_bucket` | Latency histograms |
| `resilience4j_circuitbreaker_state` | CLOSED/OPEN/HALF_OPEN per service |
| `resilience4j_ratelimiter_available_permissions` | Rate limit capacity |
| `jvm_memory_used_bytes` | JVM memory |

### Health Checks
- `/actuator/health` - Liveness (includes DB, Redis, circuit breakers)
- `/actuator/health/readiness` - Readiness for traffic

### Tracing
- Correlation IDs via `X-Correlation-ID` header
- Propagated through all services
- MDC logging for correlation

### Dashboards (Grafana)
Pre-configured dashboards for:
- Request rate, error rate, latency by service/tenant
- Circuit breaker state timeline
- Rate limit utilization per tenant
- Pricing API failure mode demonstrations

## Security

### Authentication Flow
1. Client obtains JWT from Keycloak/OIDC provider
2. Client calls Gateway with `Authorization: Bearer <jwt>`
3. Gateway validates JWT signature, expiry, issuer
4. Gateway extracts `tenant_id`, `roles` claims
5. Gateway adds `X-Tenant-ID`, `X-Roles` headers
6. Downstream services trust headers (network trust)

### Authorization
| Role | Permissions |
|------|-------------|
| `TENANT_READER` | GET /api/customers, GET /api/quotes |
| `TENANT_ADMIN` | All reader + POST/PUT/DELETE /api/customers |
| `ADMIN` | Actuator endpoints |

### Tenant Isolation
- JWT `tenant_id` claim → `X-Tenant-ID` header
- Services filter ALL queries by `tenant_id`
- Cross-tenant access returns 404 (not 403)

## Trade-offs Summary

| Decision | Trade-off |
|----------|-----------|
| WebFlux Gateway | High concurrency, but steeper learning curve |
| Centralized rate limiting | Consistent, but Redis is SPOF |
| Gateway circuit breaker | Protects all clients, but fallback logic at edge |
| Header-based tenant context | Simple, but requires network trust |
| Separate DBs | True isolation, but more operational overhead |
| Fallback responses | Typed errors, but not automatic retry |

## Future Evolution
- [ ] Add Istio/Linkerd for mTLS and traffic management
- [ ] Implement distributed tracing (OpenTelemetry/Jaeger)
- [ ] Add request/response caching for idempotent GETs
- [ ] Implement bulkhead pattern for resource isolation
- [ ] Add API versioning strategy
- [ ] Implement GraphQL federation for flexible queries