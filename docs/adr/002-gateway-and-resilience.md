# ADR 002: Gateway Architecture and Resilience Patterns

## Status
Accepted

## Context
We need an API Gateway that provides:
- Multi-tenancy with JWT validation
- Rate limiting per tenant
- Circuit breakers for downstream services
- Request/response correlation IDs
- Fallback responses for failures
- Observability (metrics, tracing)

Options for gateway technology:
1. **Spring Cloud Gateway** (WebFlux/Reactive) - Native Spring ecosystem
2. **Spring Cloud Gateway MVC** - Servlet-based, familiar paradigm
3. **Netflix Zuul 2** - Legacy, not actively maintained
4. **Kong/Traefik/Envoy** - External proxies, separate deployment
5. **Custom servlet filter** - Maximum control, maximum effort

## Decision
We chose **Spring Cloud Gateway (WebFlux/Reactive)** for this POC.

### Why Spring Cloud Gateway (Reactive)
- **Native Spring integration**: Security, Cloud, Boot auto-configuration
- **Reactive pipeline**: Non-blocking, handles high concurrency with few threads
- **Built-in filters**: Rate limiting, circuit breaker, retry, timeout
- **Service discovery**: Integrates with Spring Cloud LoadBalancer
- **WebFlux stack**: Consistent with modern Spring reactive ecosystem

### Resilience Patterns Implemented

#### 1. Circuit Breaker (Resilience4j)
```yaml
resilience4j.circuitbreaker.instances.customer-api-cb:
  failureRateThreshold: 50
  waitDurationInOpenState: 30s
  slidingWindowSize: 10
  minimumNumberOfCalls: 5
```
- Opens after 50% failures in 10 requests
- Stays open 30s, then half-open for 3 test requests
- Fallback returns typed error response (not silent failure)

#### 2. Rate Limiting (Resilience4j RateLimiter)
- Token bucket per tenant: `alpha=10/min`, `beta=30/min`
- Returns 429 with `Retry-After` header
- Headers: `X-RateLimit-Limit`, `X-RateLimit-Remaining`

#### 3. Timeout & Retry
- 5s timeout on downstream calls
- Retry GET requests 2x with exponential backoff (200ms, 400ms)
- Only retry on 5xx/timeout, never on 4xx

#### 4. Correlation IDs
- Generates UUID if missing, propagates existing
- Added to request/response headers (`X-Correlation-ID`)
- Included in log MDC for distributed tracing

## Consequences

### Positive
- **Unified resilience**: Single place for all cross-cutting concerns
- **Reactive scalability**: Handles 10K+ concurrent connections with ~10 threads
- **Spring ecosystem**: Familiar patterns, excellent documentation
- **Testability**: WebTestClient for integration tests

### Negative
- **Learning curve**: WebFlux/reactive paradigm differs from MVC
- **Blocking calls forbidden**: Must use reactive clients (WebClient, R2DBC)
- **Debugging complexity**: Stack traces less intuitive
- **Library maturity**: Some Spring Cloud Gateway features still evolving

## Alternative: Spring Cloud Gateway MVC (Servlet)
If team prefers imperative style:
```xml
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-starter-gateway-mvc</artifactId>
</dependency>
```
Trade-offs: Easier debugging, familiar thread-per-request, but less scalable.

## Gateway vs Service Mesh
For this POC, gateway handles resilience. In production Kubernetes:
- **Istio/Linkerd**: mTLS, traffic splitting, distributed tracing
- **Gateway + Sidecar**: Best of both worlds

## Observability Integration
- Prometheus metrics: `resilience4j_circuitbreaker_state`, `http_server_requests_seconds`
- Health endpoints: `/actuator/health` includes circuit breaker states
- Structured logs with correlation IDs for tracing

## Failure Handling Philosophy
**Never fail silently**:
- Circuit breaker fallback returns typed 503 with `retryAfter`
- Rate limit returns 429 with `Retry-After` header
- Timeout returns 504/503 with error details
- All errors include correlation ID for debugging

## Testing Resilience
- Unit tests: Filter logic with mocked exchanges
- Integration tests: Testcontainers for Redis/PostgreSQL
- Chaos tests: `SLOW`, `ERROR`, `UNAVAILABLE` modes on pricing-api
- Load tests: Verify rate limiting accuracy under burst

## References
- [Spring Cloud Gateway Reference](https://docs.spring.io/spring-cloud-gateway/reference/)
- [Resilience4j Circuit Breaker](https://resilience4j.readme.io/docs/circuitbreaker)
- [Reactive Streams Specification](https://www.reactive-streams.org/)
- [Rate Limiting Patterns](https://cloud.google.com/architecture/rate-limiting-strategies-techniques)