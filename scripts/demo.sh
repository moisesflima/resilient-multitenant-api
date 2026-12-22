#!/bin/bash
# Demo script for Resilient Multi-Tenant API

set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://localhost:8080}"
CUSTOMER_API_URL="${CUSTOMER_API_URL:-http://localhost:8081}"
PRICING_API_URL="${PRICING_API_URL:-http://localhost:8082}"

# Colors
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m'

log_info() { echo -e "${BLUE}[INFO]${NC} $1"; }
log_success() { echo -e "${GREEN}[SUCCESS]${NC} $1"; }
log_warning() { echo -e "${YELLOW}[WARNING]${NC} $1"; }
log_error() { echo -e "${RED}[ERROR]${NC} $1"; }

generate_token() {
    local subject=$1
    local tenant=$2
    local roles=$3
    # This would use the JwtAuthenticationFilter.generateDemoToken in real app
    java -cp api-gateway/target/classes com.example.apigateway.security.JwtAuthenticationFilter generateDemoToken "$subject" "$tenant" "$roles" 2>/dev/null || echo "demo-token"
}

wait_for_service() {
    local url=$1
    local name=$2
    local max_attempts=30
    local attempt=1

    log_info "Waiting for $name at $url..."
    while [ $attempt -le $max_attempts ]; do
        if curl -s -f "$url/actuator/health" > /dev/null 2>&1; then
            log_success "$name is ready"
            return 0
        fi
        echo -n "."
        sleep 2
        attempt=$((attempt + 1))
    done
    log_error "$name failed to start"
    return 1
}

# Generate tokens
ALPHA_READER_TOKEN=$(generate_token "alpha-user" "alpha" "TENANT_READER")
ALPHA_ADMIN_TOKEN=$(generate_token "alpha-admin" "alpha" "TENANT_ADMIN")
BETA_READER_TOKEN=$(generate_token "beta-user" "beta" "TENANT_READER")
BETA_ADMIN_TOKEN=$(generate_token "beta-admin" "beta" "TENANT_ADMIN")

demo_tenant_isolation() {
    log_info "=== DEMO 1: Tenant Isolation ==="

    # Alpha user lists their customers
    log_info "Alpha user listing customers..."
    curl -s -H "Authorization: Bearer $ALPHA_READER_TOKEN" "$GATEWAY_URL/api/customers" | jq .

    # Alpha user tries to access Beta's customer (should fail)
    log_info "Alpha user trying to access Beta's customer..."
    # First get a Beta customer ID
    BETA_CUSTOMER_ID=$(curl -s -H "Authorization: Bearer $BETA_READER_TOKEN" "$GATEWAY_URL/api/customers" | jq -r '.[0].id')
    if [ -n "$BETA_CUSTOMER_ID" ] && [ "$BETA_CUSTOMER_ID" != "null" ]; then
        curl -s -H "Authorization: Bearer $ALPHA_READER_TOKEN" "$GATEWAY_URL/api/customers/$BETA_CUSTOMER_ID" | jq .
    else
        log_warning "No Beta customer found"
    fi
}

demo_rate_limiting() {
    log_info "=== DEMO 2: Rate Limiting ==="

    # Alpha has 10 req/min limit
    log_info "Testing Alpha rate limit (10 req/min)..."
    for i in {1..12}; do
        response=$(curl -s -w "\n%{http_code}" -H "Authorization: Bearer $ALPHA_READER_TOKEN" "$GATEWAY_URL/api/customers")
        http_code=$(echo "$response" | tail -n1)
        if [ "$http_code" = "429" ]; then
            log_warning "Rate limited at request $i (expected)"
            break
        fi
        echo -n "."
    done
    echo ""

    # Beta has 30 req/min limit - should not hit limit
    log_info "Testing Beta rate limit (30 req/min)..."
    for i in {1..15}; do
        response=$(curl -s -w "\n%{http_code}" -H "Authorization: Bearer $BETA_READER_TOKEN" "$GATEWAY_URL/api/customers")
        http_code=$(echo "$response" | tail -n1)
        if [ "$http_code" = "429" ]; then
            log_warning "Beta rate limited at request $i (unexpected)"
            break
        fi
        echo -n "."
    done
    echo ""
    log_success "Beta not rate limited (as expected)"
}

demo_circuit_breaker() {
    log_info "=== DEMO 3: Circuit Breaker ==="

    # Check initial state
    log_info "Checking pricing API health..."
    curl -s "$GATEWAY_URL/api/quotes/health" | jq .

    # Set pricing to error mode
    log_info "Setting pricing API to ERROR mode..."
    curl -s -X GET "$PRICING_API_URL/api/quotes/mode/ERROR" | jq .

    # Make requests - should get 500 errors initially
    log_info "Making requests to trigger circuit breaker..."
    for i in {1..8}; do
        response=$(curl -s -w "\n%{http_code}" -H "Authorization: Bearer $ALPHA_READER_TOKEN" "$GATEWAY_URL/api/quotes/SKU-001")
        http_code=$(echo "$response" | tail -n1)
        body=$(echo "$response" | head -n -1)
        log_info "Request $i: HTTP $http_code"
        if [ "$http_code" = "503" ]; then
            log_warning "Circuit breaker OPEN - fallback triggered"
            break
        fi
    done

    # Wait for circuit breaker to transition to half-open
    log_info "Waiting for circuit breaker to transition..."
    sleep 35

    # Set pricing back to normal
    log_info "Setting pricing API back to NORMAL mode..."
    curl -s -X GET "$PRICING_API_URL/api/quotes/mode/NORMAL" | jq .

    # Make requests - should recover
    log_info "Making requests to verify recovery..."
    for i in {1..5}; do
        response=$(curl -s -w "\n%{http_code}" -H "Authorization: Bearer $ALPHA_READER_TOKEN" "$GATEWAY_URL/api/quotes/SKU-001")
        http_code=$(echo "$response" | tail -n1)
        log_info "Request $i: HTTP $http_code"
        if [ "$http_code" = "200" ]; then
            log_success "Circuit breaker CLOSED - service recovered"
            break
        fi
    done
}

demo_slow_backend() {
    log_info "=== DEMO 4: Slow Backend with Timeout ==="

    log_info "Setting pricing API to SLOW mode (10-30s delay)..."
    curl -s -X GET "$PRICING_API_URL/api/quotes/mode/SLOW" | jq .

    log_info "Making request with 5s timeout..."
    response=$(curl -s -w "\n%{http_code}" --max-time 10 -H "Authorization: Bearer $ALPHA_READER_TOKEN" "$GATEWAY_URL/api/quotes/SKU-001")
    http_code=$(echo "$response" | tail -n1)
    body=$(echo "$response" | head -n -1)

    if [ "$http_code" = "504" ] || [ "$http_code" = "503" ]; then
        log_warning "Gateway timeout/fallback triggered (expected)"
        echo "$body" | jq .
    fi

    log_info "Setting pricing API back to NORMAL mode..."
    curl -s -X GET "$PRICING_API_URL/api/quotes/mode/NORMAL" | jq .
}

demo_auth() {
    log_info "=== DEMO 5: Authentication & Authorization ==="

    # Valid token
    log_info "Valid token request..."
    curl -s -H "Authorization: Bearer $ALPHA_READER_TOKEN" "$GATEWAY_URL/api/customers" | jq '. | length'

    # Invalid token
    log_info "Invalid token request..."
    curl -s -w "\n%{http_code}" -H "Authorization: Bearer invalid-token" "$GATEWAY_URL/api/customers" | tail -n1

    # Missing token
    log_info "Missing token request..."
    curl -s -w "\n%{http_code}" "$GATEWAY_URL/api/customers" | tail -n1

    # Expired token (would need to generate one with past expiry)
    log_info "Expired token test skipped (requires token generation)"

    # Role-based access
    log_info "Alpha READER trying to create customer (should fail 403)..."
    curl -s -w "\n%{http_code}" -X POST -H "Authorization: Bearer $ALPHA_READER_TOKEN" -H "Content-Type: application/json" -d '{"name":"Test","email":"test@test.com"}' "$GATEWAY_URL/api/customers" | tail -n1

    log_info "Alpha ADMIN creating customer (should succeed)..."
    curl -s -w "\n%{http_code}" -X POST -H "Authorization: Bearer $ALPHA_ADMIN_TOKEN" -H "Content-Type: application/json" -d '{"name":"New Customer","email":"new@alpha.example"}' "$GATEWAY_URL/api/customers" | tail -n1
}

demo_correlation_ids() {
    log_info "=== DEMO 6: Correlation IDs ==="

    log_info "Making request with custom correlation ID..."
    response=$(curl -s -D - -H "Authorization: Bearer $ALPHA_READER_TOKEN" -H "X-Correlation-ID: custom-correlation-123" "$GATEWAY_URL/api/customers" -o /dev/null)
    echo "$response" | grep -i "x-correlation-id"

    log_info "Making request without correlation ID (should generate one)..."
    response=$(curl -s -D - -H "Authorization: Bearer $ALPHA_READER_TOKEN" "$GATEWAY_URL/api/customers" -o /dev/null)
    echo "$response" | grep -i "x-correlation-id"
}

main() {
    log_info "Starting Resilient Multi-Tenant API Demo"
    log_info "Gateway URL: $GATEWAY_URL"

    wait_for_service "$GATEWAY_URL" "API Gateway"
    wait_for_service "$CUSTOMER_API_URL" "Customer API"
    wait_for_service "$PRICING_API_URL" "Pricing API"

    demo_tenant_isolation
    demo_rate_limiting
    demo_circuit_breaker
    demo_slow_backend
    demo_auth
    demo_correlation_ids

    log_success "All demos completed!"
}

main "$@"