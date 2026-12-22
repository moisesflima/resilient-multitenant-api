-- V1__create_customer_tables.sql
-- Creates the customer API tables

CREATE EXTENSION IF NOT EXISTS "uuid-ossp";

-- Customers table
CREATE TABLE customers (
    id UUID PRIMARY KEY DEFAULT uuid_generate_v4(),
    tenant_id VARCHAR(100) NOT NULL,
    name VARCHAR(200) NOT NULL,
    email VARCHAR(255) NOT NULL,
    phone VARCHAR(50),
    address VARCHAR(500),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE
);

CREATE INDEX idx_customer_tenant ON customers(tenant_id);
CREATE INDEX idx_customer_email ON customers(email);
CREATE INDEX idx_customer_created ON customers(created_at);
CREATE UNIQUE INDEX uk_customer_tenant_email ON customers(tenant_id, email);

-- Seed data for demo tenants
INSERT INTO customers (tenant_id, name, email, phone, address) VALUES
('alpha', 'Alpha Corp', 'contact@alpha.example', '+1-555-0100', '100 Alpha St, Tech City'),
('alpha', 'Beta Inc', 'hello@beta.example', '+1-555-0101', '200 Beta Ave, Tech City'),
('alpha', 'Gamma Ltd', 'info@gamma.example', '+1-555-0102', '300 Gamma Blvd, Tech City'),
('beta', 'Delta Systems', 'support@delta.example', '+1-555-0200', '400 Delta Dr, Data Town'),
('beta', 'Epsilon Solutions', 'contact@epsilon.example', '+1-555-0201', '500 Epsilon Rd, Data Town'),
('beta', 'Zeta Services', 'hello@zeta.example', '+1-555-0202', '600 Zeta Ln, Data Town');