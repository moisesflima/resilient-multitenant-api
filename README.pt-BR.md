# Resilient Multi-Tenant API (PT-BR)

> **Gateway multi-tenant com autenticação JWT, rate limiting, circuit breakers, load-shedding e cenários de falha observáveis.**

## Visão Geral

Sistema de três serviços com Spring Cloud Gateway fornecendo multi-tenancy, resiliência e observabilidade:

- **API Gateway** (porta 8080): Spring Cloud Gateway WebFlux com multi-tenancy, rate limiting, circuit breakers
- **Customer API** (porta 8081): Spring Boot MVC com gerenciamento de clientes isolado por tenant
- **Pricing API** (porta 8082): Spring Boot MVC simulando serviço instável para demonstração de resiliência

## Início Rápido

### Pré-requisitos
- **Java 21** (Eclipse Temurin)
- **Maven 3.9+** (ou `./mvnw`)
- **Docker & Docker Compose**
- **8GB RAM** mínimo

### 1. Clone e Build
```bash
git clone https://github.com/example/resilient-multitenant-api.git
cd resilient-multitenant-api
./mvnw -B clean verify
```

### 2. Suba a Infraestrutura
```bash
docker compose up -d
```
Inicia:
- **PostgreSQL** em `localhost:5436` (dados de clientes)
- **Redis** em `localhost:6379` (rate limiting)
- **Prometheus** em `localhost:9092`
- **Grafana** em `localhost:3002` (admin/admin)

Opcional: **Keycloak** em `localhost:8088` (com `--profile keycloak`)

### 3. Inicie os Serviços (3 terminais)
```bash
# Terminal 1 - API Gateway (porta 8080)
cd api-gateway && ../mvnw spring-boot:run

# Terminal 2 - Customer API (porta 8081)
cd customer-api && ../mvnw spring-boot:run

# Terminal 3 - Pricing API (porta 8082)
cd pricing-api && ../mvnw spring-boot:run
```

### 4. Execute as Demos
```bash
chmod +x scripts/demo.sh
./scripts/demo.sh
```

## Demonstrações de Falha

### 1. Isolamento de Tenant
```bash
# Alpha lista seus clientes
curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers

# Alpha tenta acessar cliente do Beta (deve retornar 404)
curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers/$BETA_CUSTOMER_ID
```

### 2. Rate Limiting
```bash
# Alpha: limite 10 req/min
for i in {1..12}; do curl -s -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers; done

# Beta: limite 30 req/min (não deve atingir limite)
for i in {1..15}; do curl -s -H "Authorization: Bearer $BETA_TOKEN" http://localhost:8080/api/customers; done
```

### 3. Circuit Breaker
```bash
# Coloca pricing em modo ERROR
curl -X GET http://localhost:8082/api/quotes/mode/ERROR

# Dispara circuit breaker (500s → OPEN → 503 fallback)
for i in {1..8}; do curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/quotes/SKU-001; done

# Espera 30s, volta para NORMAL
curl -X GET http://localhost:8082/api/quotes/mode/NORMAL

# Verifica recuperação
for i in {1..5}; do curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/quotes/SKU-001; done
```

### 4. Backend Lento
```bash
# Coloca pricing em modo SLOW (atraso 10-30s)
curl -X GET http://localhost:8082/api/quotes/mode/SLOW

# Gateway timeout (5s) → 503 fallback
curl --max-time 10 -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/quotes/SKU-001

# Restaura
curl -X GET http://localhost:8082/api/quotes/mode/NORMAL
```

### 5. Autenticação e Autorização
```bash
# Token válido
curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers

# Token inválido (401)
curl -H "Authorization: Bearer invalido" http://localhost:8080/api/customers

# Sem token (401)
curl http://localhost:8080/api/customers

# Baseado em roles: READER não pode POST (403)
curl -X POST -H "Authorization: Bearer $ALPHA_READER_TOKEN" -H "Content-Type: application/json" -d '{"name":"Teste","email":"teste@teste.com"}' http://localhost:8080/api/customers

# ADMIN pode POST (201)
curl -X POST -H "Authorization: Bearer $ALPHA_ADMIN_TOKEN" -H "Content-Type: application/json" -d '{"name":"Novo","email":"novo@alpha.example"}' http://localhost:8080/api/customers
```

### 6. Correlation IDs
```bash
# Correlation ID customizado propagado
curl -H "Authorization: Bearer $ALPHA_TOKEN" -H "X-Correlation-ID: meu-id-customizado" http://localhost:8080/api/customers

# Gerado automaticamente quando ausente
curl -H "Authorization: Bearer $ALPHA_TOKEN" http://localhost:8080/api/customers
```

## Decisões de Engenharia

| Decisão | Trade-off | ADR |
|---------|-----------|-----|
| **Spring Cloud Gateway (WebFlux)** | Alta concorrência, paradigma reativo | [ADR 002](docs/adr/002-gateway-and-resilience.md) |
| **Discriminador de coluna para isolamento** | Operação simples, imposição no app | [ADR 001](docs/adr/001-tenant-isolation.md) |
| **Resilience4j circuit breaker** | Fallback centralizado, mas no gateway | [ADR 002](docs/adr/002-gateway-and-resilience.md) |
| **Token bucket rate limiting** | Justiça por tenant, Redis SPOF | [ADR 002](docs/adr/002-gateway-and-resilience.md) |
| **Respostas de fallback tipadas** | Falhas observáveis, sem sucesso silencioso | [ADR 002](docs/adr/002-gateway-and-resilience.md) |

## Qualidade

### Testes
```bash
# Testes unitários
./mvnw test

# Testes de integração (Testcontainers)
./mvnw verify -Pintegration-tests

# Qualidade de código (Checkstyle, PMD, SpotBugs)
./mvnw verify -Pci
```

### Observabilidade
- **Health**: `GET /actuator/health` (liveness), `GET /actuator/health/readiness` (readiness)
- **Métricas**: `GET /actuator/prometheus` (formato Prometheus)
- **Estado Circuit Breaker**: `GET /actuator/circuitbreakers`
- **Dashboards**: Grafana em `http://localhost:3002` (pré-configurado)

## Referência da API

### Customer API (via Gateway)
```http
GET /api/customers
Authorization: Bearer <token>
```
**Resposta**: `200 OK` com lista de clientes do tenant

```http
POST /api/customers
Authorization: Bearer <ADMIN_TOKEN>
Content-Type: application/json

{"name": "Novo Cliente", "email": "novo@tenant.example"}
```
**Resposta**: `201 Created` (requer TENANT_ADMIN)

### Pricing API (via Gateway)
```http
GET /api/quotes/{sku}
Authorization: Bearer <token>
```
**Resposta**: `200 OK` com cotação de preço

```http
GET /api/quotes/mode/{NORMAL|SLOW|ERROR|UNAVAILABLE}
```
**Resposta**: Define modo de falha (para demo/teste)

## Próximos Passos / Lições Aprendidas

### Decisões a Revisitar
1. **WebFlux vs MVC**: WebFlux poderoso mas curva de aprendizado íngreme; considerar gateway MVC para familiaridade do time
2. **Redis SPOF**: Rate limiter precisa Redis Cluster para HA em produção
3. **Confiança entre serviços**: Serviços confiam no header `X-Tenant-ID`; considerar mTLS
4. **Config dinâmica**: Thresholds do circuit breaker deveriam ser configuráveis em runtime

### Hardening para Produção
- [ ] Redis Cluster para HA do rate limiter
- [ ] mTLS entre serviços (Istio/Linkerd)
- [ ] OpenTelemetry distributed tracing
- [ ] Config dinâmica de circuit breaker
- [ ] Respostas de fallback com cache
- [ ] Cache de requisições para GETs idempotentes
- [ ] Estratégia de versionamento de API

## Documentação
- [Arquitetura e Diagramas](docs/architecture.md)
- [ADR 001: Isolamento de Tenant](docs/adr/001-tenant-isolation.md)
- [ADR 002: Gateway e Resiliência](docs/adr/002-gateway-and-resilience.md)
- [Relatório de Validação](docs/validation.md)
- [English](README.md)

## Licença
Licença MIT - veja [LICENSE](LICENSE) para detalhes.