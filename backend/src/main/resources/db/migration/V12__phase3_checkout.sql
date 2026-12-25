-- What cart, checkout, payment and orders need beyond the original tables.

-- Numbers may be skipped when a transaction rolls back. Only invoice numbers must run without gaps.
CREATE SEQUENCE customer_order_number_seq;

-- Compensation cess is charged on top of GST for a few products, and is also inside the price.
ALTER TABLE order_items
    ADD COLUMN cess_rate   numeric(5, 2)  NOT NULL DEFAULT 0,
    ADD COLUMN cess_amount numeric(12, 2) NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_order_items_cess CHECK (cess_rate >= 0 AND cess_amount >= 0);

-- The delivery fee includes GST too. The rate is kept, because the invoice is written later.
ALTER TABLE customer_orders
    ADD COLUMN delivery_gst_rate numeric(5, 2) NOT NULL DEFAULT 0,
    -- Set while an online payment is awaited. After it, the order is cancelled and its stock released.
    ADD COLUMN payment_due_at    timestamptz;
CREATE INDEX ix_customer_orders_awaiting_payment ON customer_orders (payment_due_at)
    WHERE payment_status = 'PENDING' AND payment_due_at IS NOT NULL;

-- The shop's name, address and tax number as they were on the day, so that a reprint is the same invoice.
ALTER TABLE invoices ADD COLUMN seller jsonb NOT NULL DEFAULT '{}';

-- An online order has one payment, which the customer may attempt several times at the gateway.
CREATE UNIQUE INDEX uq_payments_order ON payments (order_id) WHERE order_id IS NOT NULL;

CREATE INDEX ix_refunds_unfinished ON refunds (created_at) WHERE status IN ('REQUESTED', 'PROCESSING');
