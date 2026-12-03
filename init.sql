CREATE TABLE products(
	id BIGSERIAL PRIMARY KEY,
	name VARCHAR(100) NOT NULL,
	stock INT NOT NULL CHECK (stock >= 0)
);

CREATE TABLE orders(
	id BIGSERIAL PRIMARY KEY,
	product_id BIGINT NOT NULL,
	quantity INT NOT NULL CHECK (quantity >0),
	status VARCHAR(20) NOT NULL DEFAULT 'CREATED',
	created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
	idempotency_key VARCHAR(64) UNIQUE
);

CREATE INDEX idx_orders_created_time ON orders (created_at) WHERE status = 'CREATED';

CREATE INDEX idx_orders_product_status_time ON orders (product_id,status, created_at DESC);
    
INSERT INTO products (name, stock) VALUES ('生椰拿铁', 10);
