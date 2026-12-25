-- Stock. Online orders and the in-store till both move the same inventory row.

CREATE TABLE suppliers (
    id           uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    name         varchar(150) NOT NULL,
    gstin        varchar(15),
    contact_name varchar(120),
    phone        varchar(16),
    email        varchar(254),
    address      varchar(500),
    active       boolean      NOT NULL DEFAULT true,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    updated_at   timestamptz  NOT NULL DEFAULT now(),
    created_by   uuid         REFERENCES users (id),
    updated_by   uuid         REFERENCES users (id),
    version      bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_suppliers_gstin UNIQUE (gstin)
);

CREATE TABLE purchase_orders (
    id                      uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    po_number               varchar(30)    NOT NULL,
    store_id                uuid           NOT NULL REFERENCES stores (id),
    supplier_id             uuid           NOT NULL REFERENCES suppliers (id),
    status                  varchar(20)    NOT NULL DEFAULT 'DRAFT',
    supplier_invoice_number varchar(40),
    ordered_on              date,
    expected_on             date,
    received_at             timestamptz,
    subtotal                numeric(14, 2) NOT NULL DEFAULT 0,
    tax_total               numeric(14, 2) NOT NULL DEFAULT 0,
    grand_total             numeric(14, 2) NOT NULL DEFAULT 0,
    notes                   varchar(500),
    created_at              timestamptz    NOT NULL DEFAULT now(),
    updated_at              timestamptz    NOT NULL DEFAULT now(),
    created_by              uuid           REFERENCES users (id),
    updated_by              uuid           REFERENCES users (id),
    version                 bigint         NOT NULL DEFAULT 0,
    CONSTRAINT uq_purchase_orders_number UNIQUE (po_number),
    CONSTRAINT uq_purchase_orders_supplier_invoice UNIQUE (supplier_id, supplier_invoice_number),
    CONSTRAINT ck_purchase_orders_status CHECK (status IN ('DRAFT', 'ORDERED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CANCELLED')),
    CONSTRAINT ck_purchase_orders_totals CHECK (subtotal >= 0 AND tax_total >= 0 AND grand_total >= 0)
);
CREATE INDEX ix_purchase_orders_supplier ON purchase_orders (supplier_id);
CREATE INDEX ix_purchase_orders_store_status ON purchase_orders (store_id, status);

CREATE TABLE purchase_order_items (
    id                uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    purchase_order_id uuid           NOT NULL REFERENCES purchase_orders (id) ON DELETE CASCADE,
    variant_id        uuid           NOT NULL REFERENCES product_variants (id),
    ordered_quantity  numeric(12, 3) NOT NULL,
    received_quantity numeric(12, 3) NOT NULL DEFAULT 0,
    unit_cost         numeric(12, 2) NOT NULL,
    gst_rate          numeric(5, 2)  NOT NULL,
    CONSTRAINT uq_purchase_order_items_variant UNIQUE (purchase_order_id, variant_id),
    CONSTRAINT ck_purchase_order_items_quantity CHECK (ordered_quantity > 0 AND received_quantity >= 0),
    CONSTRAINT ck_purchase_order_items_cost CHECK (unit_cost >= 0 AND gst_rate BETWEEN 0 AND 100)
);
CREATE INDEX ix_purchase_order_items_variant ON purchase_order_items (variant_id);

CREATE TABLE inventory (
    id                uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id          uuid           NOT NULL REFERENCES stores (id),
    variant_id        uuid           NOT NULL REFERENCES product_variants (id),
    on_hand_quantity  numeric(12, 3) NOT NULL DEFAULT 0,
    reserved_quantity numeric(12, 3) NOT NULL DEFAULT 0,
    reorder_level     numeric(12, 3) NOT NULL DEFAULT 0,
    updated_at        timestamptz    NOT NULL DEFAULT now(),
    version           bigint         NOT NULL DEFAULT 0,
    CONSTRAINT uq_inventory_store_variant UNIQUE (store_id, variant_id),
    -- Last line of defence against overselling: the database refuses it whatever the code does.
    CONSTRAINT ck_inventory_not_oversold CHECK (reserved_quantity >= 0 AND on_hand_quantity >= reserved_quantity),
    CONSTRAINT ck_inventory_reorder CHECK (reorder_level >= 0)
);
CREATE INDEX ix_inventory_variant ON inventory (variant_id);
CREATE INDEX ix_inventory_low_stock ON inventory (store_id) WHERE on_hand_quantity - reserved_quantity <= reorder_level;

CREATE TABLE inventory_batches (
    id                     uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    inventory_id           uuid           NOT NULL REFERENCES inventory (id),
    purchase_order_item_id uuid           REFERENCES purchase_order_items (id),
    batch_number           varchar(60)    NOT NULL,
    manufactured_on        date,
    expires_on             date,
    received_quantity      numeric(12, 3) NOT NULL,
    remaining_quantity     numeric(12, 3) NOT NULL,
    unit_cost              numeric(12, 2),
    created_at             timestamptz    NOT NULL DEFAULT now(),
    created_by             uuid           REFERENCES users (id),
    version                bigint         NOT NULL DEFAULT 0,
    CONSTRAINT uq_inventory_batches_number UNIQUE (inventory_id, batch_number),
    CONSTRAINT ck_inventory_batches_quantity CHECK (remaining_quantity BETWEEN 0 AND received_quantity),
    CONSTRAINT ck_inventory_batches_dates CHECK (expires_on >= manufactured_on)
);
CREATE INDEX ix_inventory_batches_expiry ON inventory_batches (expires_on) WHERE remaining_quantity > 0;
CREATE INDEX ix_inventory_batches_po_item ON inventory_batches (purchase_order_item_id);

CREATE TABLE inventory_transactions (
    id               bigint         PRIMARY KEY GENERATED ALWAYS AS IDENTITY,
    inventory_id     uuid           NOT NULL REFERENCES inventory (id),
    batch_id         uuid           REFERENCES inventory_batches (id),
    transaction_type varchar(20)    NOT NULL,
    on_hand_delta    numeric(12, 3) NOT NULL DEFAULT 0,
    reserved_delta   numeric(12, 3) NOT NULL DEFAULT 0,
    on_hand_after    numeric(12, 3) NOT NULL,
    reserved_after   numeric(12, 3) NOT NULL,
    reference_type   varchar(30),
    reference_id     uuid,
    reason           varchar(255),
    created_at       timestamptz    NOT NULL DEFAULT now(),
    created_by       uuid           REFERENCES users (id),
    CONSTRAINT ck_inventory_transactions_type CHECK (transaction_type IN
        ('PURCHASE_IN', 'STOCK_IN', 'STOCK_OUT', 'RESERVE', 'RELEASE', 'ONLINE_SALE', 'POS_SALE',
         'RETURN_IN', 'ADJUSTMENT', 'EXPIRED', 'DAMAGED')),
    CONSTRAINT ck_inventory_transactions_moves CHECK (on_hand_delta <> 0 OR reserved_delta <> 0)
);
CREATE INDEX ix_inventory_transactions_inventory ON inventory_transactions (inventory_id, created_at DESC);
CREATE INDEX ix_inventory_transactions_reference ON inventory_transactions (reference_type, reference_id);
CREATE INDEX ix_inventory_transactions_batch ON inventory_transactions (batch_id);
