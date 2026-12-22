# Resilient Multi-Tenant API

> **A tenant-aware gateway with JWT authorization, rate limits, circuit breakers, load-shedding and observable failure scenarios.**

[![CI](https://github.com/example/resilient-multitenant-api/actions/workflows/ci.yml/badge.svg)](https://github.com/example/resilient-multitenant-api/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
[![Java 21](https://img.shields.io/badge/Java-21-blue.svg)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot 3.3](https://img.shields.io/badge/Spring%20Boot-3.3.2-green.svg)](https://spring.io/projects/spring-boot)
[![Spring Cloud 2023](https://img.shields.io/badge/Spring%20Cloud-2023.0.3-green.svg)](https://spring.io/projects/spring-cloud)

## Architecture at a Glance

Three-service system with Spring Cloud Gateway providing multi-tenancy, resilience, and observability:

```mermaid
C4Container
title Container Diagram - Resilient Multi-Tenant API
Container_Boundary(gatewayBoundary, "API Gateway (Spring Cloud Gateway)") {
    Container(gatewayWeb, "Gateway Server", "Spring WebFlux", "Reactive HTTP")
    Container(tenantFilter, "Tenant Filter", "GatewayFilter", "X-Tenant-ID from JWT")
    Container(rateLimitFilter, "Rate Limit", "GatewayFilter + Resilience4j", "Token bucket per tenant")
    Container(circuitBreaker, "Circuit Breaker", "Resilience4j", "Failure detection + fallback")
    Container(correlationFilter, "Correlation ID", "GatewayFilter", "X-Correlation-ID")
}
Container_Boundary(customerBoundary, "Customer API (Spring Boot)") {
    Container(customerWeb, "REST API", "Spring MVC", "Customer CRUD")
    Container(customerDb, "PostgreSQL", "Relational", "Tenant-scoped data")
}
Container_Boundary(pricingBoundary, "Pricing API (Spring Boot)") {
    Container(pricingWeb, "REST API", "Spring MVC", "Quotes + failure modes")
}
Container(redis, "Redis", "In-memory", "Rate limiter state")
Rel(gatewayWeb, customerWeb, "HTTP + X-Tenant-ID")
Rel(gatewayWeb, pricingWeb, "HTTP + X-Tenant-ID")
Rel(gatewayWeb, redis, "Rate limit state")
```

## Key Flows

### 1. Multi-Tenant Request
```
JWT → Gateway validates → Extract tenant_id → X-Tenant-ID header → Downstream services filter by tenant_id
```

### 2. Rate Limiting
```
Token bucket per tenant: alpha=10/min, beta=30/min → 429 with Retry-After when exceeded
```

### 3. Circuit Breaker
```
50% failure rate in 10 requests → OPEN (30s) → HALF-OPEN (3 test requests) → CLOSED on success
Fallback: Typed 503 with retryAfter
```

### 4. Failure Modes (Pricing API)
```
NORMAL → OK
SLOW (10-30s) → Gateway timeout (5s) → 503 fallback
ERROR → 500 → Circuit breaker triggers
UNAVAILABLE → 503 → Circuit breaker triggers
```

## Quick Start

### Prerequisites
- **Java 21** (Eclipse Temurin)
- **Maven 3.9+** (or `./mvnw`)
- **Docker & Docker Compose**
- **8GB RAM** minimum

### 1. Clone and Build
```bash
git clone https://github.com/example/resilient-multitenant-api.git
cd resilient-multitenant-api
./mvnw -B clean verify
```

### 2. Start Infrastructure
```bash
docker compose up -d
```
Starts:
- **PostgreSQL** on `localhost:5436` (customer data)
- **Redis** on `localhost:6379` (rate limiting)
- **Prometheus** on `localhost:9092`
- **Grafana** on `localhost:3002` (admin/admin)

Optional: **Keycloak** on `localhost:8088` (with `--profile keycloak`)

### 3. Start Services (3 terminals)
```bash
# Terminal 1 - API Gateway (port 8080)
cd api-gateway && ../mvnw spring-boot:run

# Terminal 2 - Customer API (port 8081)
cd customer-api && ../mvnw spring-boot:run

# Terminal 3 - Pricing API (port 8082)
cd pricing-api && ../mvnw spring-boot:run
```

### 4. Generate Demo Tokens
```bash
# Using the demo token generator (requires compiled classes)
cd api-gateway && ../mvnw compile exec:java -Dexec.mainClass=com.example.apigateway.security.JwtAuthenticationFilter -Dexec.args="alpha-user alpha TENANT_READER"
```
Or use the demo script which generates tokens internally.

### 5. Run Demos
```bash
chmod +x scripts/demo.sh
./scripts/demo.sh
```

## Try the Failure Demos

### 1. Tenant Isolation
```bash
# Alpha user lists their customers
curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers

# Alpha tries to access Beta's customer (should 404)
curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers/$BETA_CUSTOMER_ID
```

### 2. Rate Limiting
```bash
# Alpha limit: 10 req/min
for i in {1..12}; do curl -s -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers; done

# Beta limit: 30 req/min (should not hit limit)
for i in {1..15}; do curl -s -H "Authorization: Bearer $BETA_TOKEN" http://localhost:8080/api/customers; done
```

### 3. Circuit Breaker
```bash
# Set pricing to ERROR mode
curl -X GET http://localhost:8082/api/quotes/mode/ERROR

# Trigger circuit breaker (500s → OPEN → 503 fallback)
for i in {1..8}; do curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/quotes/SKU-001; done

# Wait 30s, set back to NORMAL
curl -X GET http://localhost:8082/api/quotes/mode/NORMAL

# Verify recovery
for i in {1..5}; do curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/quotes/SKU-001; done
```

### 4. Slow Backend
```bash
# Set pricing to SLOW mode (10-30s delay)
curl -X GET http://localhost:8082/api/quotes/mode/SLOW

# Gateway timeout (5s) → 503 fallback
curl --max-time 10 -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/quotes/SKU-001

# Restore
curl -X GET http://localhost:8082/api/quotes/mode/NORMAL
```

### 5. Auth & Authorization
```bash
# Valid token
curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers

# Invalid token (401)
curl -H "Authorization: Bearer invalid" http://localhost:8080/api/customers

# Missing token (401)
curl http://localhost:8080/api/customers

# Role-based: READER cannot POST (403)
curl -X POST -H "Authorization: Bearer $ALPHA_READER_TOKEN" -H "Content-Type: application/json" -d '{"name":"Test","email":"test@test.com"}' http://localhost:8080/api/customers

# ADMIN can POST (201)
curl -X POST -H "Authorization: Bearer $ALPHA_ADMIN_TOKEN" -H "Content-Type: application/json" -d '{"name":"New","email":"new@alpha.example"}' http://localhost:8080/api/customers
```

### 6. Correlation IDs
```bash
# Custom correlation ID propagated
curl -H "Authorization: Bearer $ALPHA_TOKEN" -H "X-Correlation-ID: my-custom-id" http://localhost:8080/api/customers

# Generated when missing
curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers
```

## Key Engineering Decisions

| Decision | Trade-off | ADR |
|----------|-----------|-----|
| **Spring Cloud Gateway (WebFlux)** | High concurrency, reactive paradigm | [ADR 002](docs/adr/002-gateway-and-resilience.md) |
| **Column discriminator tenant isolation** | Simple ops, app-level enforcement | [ADR 001](docs/adr/001-tenant-isolation.md) |
| **Resilience4j circuit breaker** | Centralized fallback, but at gateway | [ADR 002](docs/adr/002-gateway-and-resilience.md) |
| **Token bucket rate limiting** | Per-tenant fairness, Redis SPOF | [ADR 002](docs/adr/002-gateway-and-resilience.md) |
| **Typed fallback responses** | Observable failures, no silent success | [ADR 002](docs/adr/002-gateway-and-resilience.md) |

## Quality

### Tests
```bash
# Unit tests
./mvnw test

# Integration tests (Testcontainers)
./mvnw verify -Pintegration-tests

# Code quality (Checkstyle, PMD, SpotBugs)
./mvnw verify -Pci
```

### Observability
- **Health**: `GET /actuator/health` (liveness), `GET /actuator/health/readiness` (readiness)
- **Metrics**: `GET /actuator/prometheus` (Prometheus format)
- **Circuit Breaker State**: `GET /actuator/circuitbreakers`
- **Dashboards**: Grafana at `http://localhost:3002` (pre-configured)

## API Reference

### Customer API (via Gateway)
```http
GET /api/customers
Authorization: Bearer <token>
```
**Response**: `200 OK` with tenant-scoped customer list

```http
POST /api/customers
Authorization: Bearer <ADMIN_TOKEN>
Content-Type: application/json

{"name": "New Customer", "email": "new@tenant.example"}
```
**Response**: `201 Created` (requires TENANT_ADMIN)

### Pricing API (via Gateway)
```http
GET /api/quotes/{sku}
Authorization: Bearer <token>
```
**Response**: `200 OK` with price quote

```http
GET /api/quotes/mode/{NORMAL|SLOW|ERROR|UNAVAILABLE}
```
**Response**: Sets failure mode (for demo/testing)

## What I Learned / Next Steps

### Decisions I'd Revisit
1. **WebFlux vs MVC**: WebFlux powerful but steep learning curve; consider MVC gateway for team familiarity
2. **Redis SPOF**: Rate limiter needs Redis Cluster for production HA
3. **Service trust**: Services trust `X-Tenant-ID` header; consider mutual TLS
4. **Dynamic config**: Circuit breaker thresholds should be configurable at runtime

### Production Hardening
- [ ] Redis Cluster for rate limiter HA
- [ ] mTLS between services (Istio/Linkerd)
- [ ] OpenTelemetry distributed tracing
- [ ] Dynamic circuit breaker config
- [ ] Cached fallback responses
- [ ] Request caching for idempotent GETs
- [ ] API versioning strategy

## Documentation
- [Architecture & Diagrams](docs/architecture.md)
- [ADR 001: Tenant Isolation](docs/adr/001-tenant-isolation.md)
- [ADR 002: Gateway & Resilience](docs/adr/002-gateway-and-resilience.md)
- [Validation Report](docs/validation.md)
- [Português](README.pt-BR.md)

## License
MIT License - see [LICENSE](LICENSE) for details.