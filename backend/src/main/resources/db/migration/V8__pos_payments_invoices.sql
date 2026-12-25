-- In-store billing, payments for both channels, refunds and GST invoices.

CREATE TABLE pos_transactions (
    id             uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    bill_number    varchar(30)    NOT NULL,
    store_id       uuid           NOT NULL REFERENCES stores (id),
    cashier_id     uuid           NOT NULL REFERENCES users (id),
    customer_id    uuid           REFERENCES users (id),
    -- Sent by the till with each bill, so a retry never bills twice.
    idempotency_key varchar(64)   NOT NULL,
    status         varchar(20)    NOT NULL DEFAULT 'COMPLETED',
    items_total    numeric(12, 2) NOT NULL,
    discount_total numeric(12, 2) NOT NULL DEFAULT 0,
    tax_total      numeric(12, 2) NOT NULL,
    rounding       numeric(4, 2)  NOT NULL DEFAULT 0,
    grand_total    numeric(12, 2) NOT NULL,
    voided_at      timestamptz,
    voided_by      uuid           REFERENCES users (id),
    void_reason    varchar(300),
    created_at     timestamptz    NOT NULL DEFAULT now(),
    updated_at     timestamptz    NOT NULL DEFAULT now(),
    version        bigint         NOT NULL DEFAULT 0,
    CONSTRAINT uq_pos_transactions_bill UNIQUE (bill_number),
    CONSTRAINT uq_pos_transactions_idempotency UNIQUE (cashier_id, idempotency_key),
    CONSTRAINT ck_pos_transactions_status CHECK (status IN ('COMPLETED', 'VOIDED')),
    CONSTRAINT ck_pos_transactions_void CHECK ((status = 'VOIDED') = (voided_at IS NOT NULL)),
    CONSTRAINT ck_pos_transactions_amounts CHECK (items_total >= 0 AND discount_total >= 0 AND tax_total >= 0 AND grand_total >= 0),
    CONSTRAINT ck_pos_transactions_total CHECK (grand_total = items_total - discount_total + rounding)
);
CREATE INDEX ix_pos_transactions_store ON pos_transactions (store_id, created_at DESC);
CREATE INDEX ix_pos_transactions_cashier ON pos_transactions (cashier_id, created_at DESC);
CREATE INDEX ix_pos_transactions_customer ON pos_transactions (customer_id);

CREATE TABLE pos_transaction_items (
    id                 uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    pos_transaction_id uuid           NOT NULL REFERENCES pos_transactions (id) ON DELETE CASCADE,
    variant_id         uuid           NOT NULL REFERENCES product_variants (id),
    product_name       varchar(200)   NOT NULL,
    variant_name       varchar(80)    NOT NULL,
    sku                varchar(40)    NOT NULL,
    hsn_code           varchar(8),
    quantity           numeric(12, 3) NOT NULL,
    mrp                numeric(12, 2) NOT NULL,
    unit_price         numeric(12, 2) NOT NULL,
    discount           numeric(12, 2) NOT NULL DEFAULT 0,
    gst_rate           numeric(5, 2)  NOT NULL,
    tax_amount         numeric(12, 2) NOT NULL,
    line_total         numeric(12, 2) NOT NULL,
    CONSTRAINT ck_pos_transaction_items_quantity CHECK (quantity > 0),
    CONSTRAINT ck_pos_transaction_items_amounts CHECK (unit_price >= 0 AND discount >= 0 AND tax_amount >= 0 AND line_total >= 0)
);
CREATE INDEX ix_pos_transaction_items_transaction ON pos_transaction_items (pos_transaction_id);
CREATE INDEX ix_pos_transaction_items_variant ON pos_transaction_items (variant_id);

-- Belongs to an online order or a till bill. A bill can be split over several payments.
CREATE TABLE payments (
    id                  uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id            uuid           REFERENCES customer_orders (id),
    pos_transaction_id  uuid           REFERENCES pos_transactions (id),
    method              varchar(20)    NOT NULL,
    status              varchar(20)    NOT NULL DEFAULT 'CREATED',
    amount              numeric(12, 2) NOT NULL,
    currency            char(3)        NOT NULL DEFAULT 'INR',
    provider            varchar(30),
    provider_order_id   varchar(80),
    provider_payment_id varchar(80),
    failure_reason      varchar(300),
    paid_at             timestamptz,
    created_at          timestamptz    NOT NULL DEFAULT now(),
    updated_at          timestamptz    NOT NULL DEFAULT now(),
    created_by          uuid           REFERENCES users (id),
    updated_by          uuid           REFERENCES users (id),
    version             bigint         NOT NULL DEFAULT 0,
    CONSTRAINT ck_payments_source CHECK (num_nonnulls(order_id, pos_transaction_id) = 1),
    CONSTRAINT ck_payments_method CHECK (method IN ('COD', 'CASH', 'UPI', 'CARD')),
    CONSTRAINT ck_payments_status CHECK (status IN ('CREATED', 'AUTHORIZED', 'CAPTURED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_payments_amount CHECK (amount > 0),
    CONSTRAINT uq_payments_provider_order UNIQUE (provider, provider_order_id),
    CONSTRAINT uq_payments_provider_payment UNIQUE (provider, provider_payment_id)
);
CREATE INDEX ix_payments_order ON payments (order_id);
CREATE INDEX ix_payments_pos_transaction ON payments (pos_transaction_id);

CREATE TABLE refunds (
    id                 uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    payment_id         uuid           NOT NULL REFERENCES payments (id),
    order_issue_id     uuid           REFERENCES order_issues (id),
    amount             numeric(12, 2) NOT NULL,
    reason             varchar(300)   NOT NULL,
    status             varchar(20)    NOT NULL DEFAULT 'REQUESTED',
    provider_refund_id varchar(80),
    processed_at       timestamptz,
    created_at         timestamptz    NOT NULL DEFAULT now(),
    updated_at         timestamptz    NOT NULL DEFAULT now(),
    created_by         uuid           REFERENCES users (id),
    updated_by         uuid           REFERENCES users (id),
    version            bigint         NOT NULL DEFAULT 0,
    CONSTRAINT uq_refunds_provider UNIQUE (provider_refund_id),
    CONSTRAINT ck_refunds_status CHECK (status IN ('REQUESTED', 'PROCESSING', 'COMPLETED', 'FAILED', 'REJECTED')),
    CONSTRAINT ck_refunds_amount CHECK (amount > 0)
);
CREATE INDEX ix_refunds_payment ON refunds (payment_id);
CREATE INDEX ix_refunds_issue ON refunds (order_issue_id);

-- Gateways resend webhooks. The unique event id makes each one count once.
CREATE TABLE payment_webhook_events (
    id           bigint      PRIMARY KEY GENERATED ALWAYS AS IDENTITY,
    provider     varchar(30) NOT NULL,
    event_id     varchar(100) NOT NULL,
    event_type   varchar(80) NOT NULL,
    payload      jsonb       NOT NULL,
    received_at  timestamptz NOT NULL DEFAULT now(),
    processed_at timestamptz,
    CONSTRAINT uq_payment_webhook_events UNIQUE (provider, event_id)
);

-- GST invoice numbers must run without gaps within a financial year. This row is locked while one is issued.
CREATE TABLE invoice_sequences (
    store_id       uuid    NOT NULL REFERENCES stores (id),
    financial_year char(7) NOT NULL,
    last_number    integer NOT NULL DEFAULT 0,
    PRIMARY KEY (store_id, financial_year),
    CONSTRAINT ck_invoice_sequences_year CHECK (financial_year ~ '^[0-9]{4}-[0-9]{2}$')
);

CREATE TABLE invoices (
    id                 uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    -- GST rules cap an invoice number at 16 characters.
    invoice_number     varchar(16)    NOT NULL,
    store_id           uuid           NOT NULL REFERENCES stores (id),
    order_id           uuid           REFERENCES customer_orders (id),
    pos_transaction_id uuid           REFERENCES pos_transactions (id),
    buyer_name         varchar(150),
    buyer_gstin        varchar(15),
    place_of_supply    char(2)        NOT NULL,
    taxable_amount     numeric(12, 2) NOT NULL,
    cgst_amount        numeric(12, 2) NOT NULL DEFAULT 0,
    sgst_amount        numeric(12, 2) NOT NULL DEFAULT 0,
    igst_amount        numeric(12, 2) NOT NULL DEFAULT 0,
    cess_amount        numeric(12, 2) NOT NULL DEFAULT 0,
    rounding           numeric(4, 2)  NOT NULL DEFAULT 0,
    total_amount       numeric(12, 2) NOT NULL,
    pdf_key            varchar(300),
    issued_at          timestamptz    NOT NULL DEFAULT now(),
    created_by         uuid           REFERENCES users (id),
    CONSTRAINT uq_invoices_number UNIQUE (store_id, invoice_number),
    CONSTRAINT uq_invoices_order UNIQUE (order_id),
    CONSTRAINT uq_invoices_pos UNIQUE (pos_transaction_id),
    CONSTRAINT ck_invoices_source CHECK (num_nonnulls(order_id, pos_transaction_id) = 1),
    CONSTRAINT ck_invoices_tax_kind CHECK (igst_amount = 0 OR (cgst_amount = 0 AND sgst_amount = 0)),
    CONSTRAINT ck_invoices_total CHECK (total_amount
        = taxable_amount + cgst_amount + sgst_amount + igst_amount + cess_amount + rounding)
);
CREATE INDEX ix_invoices_issued ON invoices (store_id, issued_at);
