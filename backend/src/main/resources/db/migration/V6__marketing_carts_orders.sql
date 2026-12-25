-- Offers, coupons, carts and online orders. All selling prices include GST.

CREATE TABLE offers (
    id                 uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    name               varchar(120)   NOT NULL,
    description        varchar(500),
    offer_type         varchar(20)    NOT NULL,
    scope              varchar(20)    NOT NULL,
    discount_value     numeric(12, 2),
    max_discount       numeric(12, 2),
    buy_quantity       integer,
    get_quantity       integer,
    min_purchase_value numeric(12, 2) NOT NULL DEFAULT 0,
    first_order_only   boolean        NOT NULL DEFAULT false,
    priority           integer        NOT NULL DEFAULT 0,
    starts_at          timestamptz    NOT NULL,
    ends_at            timestamptz    NOT NULL,
    active             boolean        NOT NULL DEFAULT true,
    created_at         timestamptz    NOT NULL DEFAULT now(),
    updated_at         timestamptz    NOT NULL DEFAULT now(),
    created_by         uuid           REFERENCES users (id),
    updated_by         uuid           REFERENCES users (id),
    version            bigint         NOT NULL DEFAULT 0,
    CONSTRAINT ck_offers_type CHECK (offer_type IN ('PERCENTAGE', 'FLAT', 'BUY_X_GET_Y')),
    CONSTRAINT ck_offers_scope CHECK (scope IN ('ORDER', 'CATEGORY', 'BRAND', 'PRODUCT')),
    CONSTRAINT ck_offers_value CHECK (
        (offer_type = 'PERCENTAGE' AND discount_value IS NOT NULL AND discount_value > 0 AND discount_value <= 100)
        OR (offer_type = 'FLAT' AND discount_value IS NOT NULL AND discount_value > 0)
        OR (offer_type = 'BUY_X_GET_Y' AND buy_quantity IS NOT NULL AND get_quantity IS NOT NULL
            AND buy_quantity > 0 AND get_quantity > 0 AND scope <> 'ORDER')),
    CONSTRAINT ck_offers_period CHECK (ends_at > starts_at),
    CONSTRAINT ck_offers_amounts CHECK (min_purchase_value >= 0 AND max_discount > 0)
);
CREATE INDEX ix_offers_live ON offers (starts_at, ends_at) WHERE active;

CREATE TABLE offer_targets (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    offer_id    uuid NOT NULL REFERENCES offers (id) ON DELETE CASCADE,
    category_id uuid REFERENCES categories (id),
    brand_id    uuid REFERENCES brands (id),
    product_id  uuid REFERENCES products (id),
    CONSTRAINT ck_offer_targets_one CHECK (num_nonnulls(category_id, brand_id, product_id) = 1),
    CONSTRAINT uq_offer_targets UNIQUE NULLS NOT DISTINCT (offer_id, category_id, brand_id, product_id)
);
CREATE INDEX ix_offer_targets_category ON offer_targets (category_id);
CREATE INDEX ix_offer_targets_brand ON offer_targets (brand_id);
CREATE INDEX ix_offer_targets_product ON offer_targets (product_id);

CREATE TABLE coupons (
    id                 uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    code               varchar(30)    NOT NULL,
    description        varchar(300),
    discount_type      varchar(20)    NOT NULL,
    discount_value     numeric(12, 2) NOT NULL,
    max_discount       numeric(12, 2),
    min_purchase_value numeric(12, 2) NOT NULL DEFAULT 0,
    first_order_only   boolean        NOT NULL DEFAULT false,
    usage_limit        integer,
    used_count         integer        NOT NULL DEFAULT 0,
    per_customer_limit integer        NOT NULL DEFAULT 1,
    starts_at          timestamptz    NOT NULL,
    ends_at            timestamptz    NOT NULL,
    active             boolean        NOT NULL DEFAULT true,
    created_at         timestamptz    NOT NULL DEFAULT now(),
    updated_at         timestamptz    NOT NULL DEFAULT now(),
    created_by         uuid           REFERENCES users (id),
    updated_by         uuid           REFERENCES users (id),
    version            bigint         NOT NULL DEFAULT 0,
    CONSTRAINT uq_coupons_code UNIQUE (code),
    CONSTRAINT ck_coupons_code CHECK (code = upper(code)),
    CONSTRAINT ck_coupons_type CHECK (discount_type IN ('PERCENTAGE', 'FLAT')),
    CONSTRAINT ck_coupons_value CHECK (discount_value > 0 AND (discount_type <> 'PERCENTAGE' OR discount_value <= 100)),
    CONSTRAINT ck_coupons_amounts CHECK (min_purchase_value >= 0 AND max_discount > 0),
    CONSTRAINT ck_coupons_usage CHECK (used_count >= 0 AND per_customer_limit > 0 AND (usage_limit IS NULL OR used_count <= usage_limit)),
    CONSTRAINT ck_coupons_period CHECK (ends_at > starts_at)
);

CREATE TABLE shopping_carts (
    id         uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    store_id   uuid        NOT NULL REFERENCES stores (id),
    coupon_id  uuid        REFERENCES coupons (id),
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    version    bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uq_shopping_carts_user_store UNIQUE (user_id, store_id)
);

CREATE TABLE cart_items (
    id         uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    cart_id    uuid           NOT NULL REFERENCES shopping_carts (id) ON DELETE CASCADE,
    variant_id uuid           NOT NULL REFERENCES product_variants (id),
    quantity   numeric(12, 3) NOT NULL,
    created_at timestamptz    NOT NULL DEFAULT now(),
    updated_at timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT uq_cart_items_variant UNIQUE (cart_id, variant_id),
    CONSTRAINT ck_cart_items_quantity CHECK (quantity > 0)
);
CREATE INDEX ix_cart_items_variant ON cart_items (variant_id);

CREATE TABLE customer_orders (
    id                    uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    order_number          varchar(30)    NOT NULL,
    store_id              uuid           NOT NULL REFERENCES stores (id),
    user_id               uuid           NOT NULL REFERENCES users (id),
    -- Sent by the app with each checkout, so a retried request returns the first order instead of a second one.
    idempotency_key       varchar(64)    NOT NULL,
    status                varchar(30)    NOT NULL DEFAULT 'ORDER_PLACED',
    payment_method        varchar(20)    NOT NULL,
    payment_status        varchar(20)    NOT NULL DEFAULT 'PENDING',
    delivery_type         varchar(20)    NOT NULL,
    delivery_zone_id      uuid           NOT NULL REFERENCES delivery_zones (id),
    delivery_slot_id      uuid           REFERENCES delivery_slots (id),
    delivery_date         date,
    -- Copied from the address book, so later edits there don't rewrite past orders.
    recipient_name        varchar(120)   NOT NULL,
    recipient_phone       varchar(16)    NOT NULL,
    address_line1         varchar(200)   NOT NULL,
    address_line2         varchar(200),
    landmark              varchar(120),
    city                  varchar(80)    NOT NULL,
    state                 varchar(80)    NOT NULL,
    pincode               char(6)        NOT NULL,
    latitude              numeric(9, 6),
    longitude             numeric(9, 6),
    delivery_instructions varchar(300),
    coupon_id             uuid           REFERENCES coupons (id),
    items_total           numeric(12, 2) NOT NULL,
    discount_total        numeric(12, 2) NOT NULL DEFAULT 0,
    loyalty_discount      numeric(12, 2) NOT NULL DEFAULT 0,
    delivery_fee          numeric(12, 2) NOT NULL DEFAULT 0,
    tax_total             numeric(12, 2) NOT NULL,
    grand_total           numeric(12, 2) NOT NULL,
    packed_by             uuid           REFERENCES users (id),
    cancelled_at          timestamptz,
    cancellation_reason   varchar(300),
    delivered_at          timestamptz,
    created_at            timestamptz    NOT NULL DEFAULT now(),
    updated_at            timestamptz    NOT NULL DEFAULT now(),
    created_by            uuid           REFERENCES users (id),
    updated_by            uuid           REFERENCES users (id),
    version               bigint         NOT NULL DEFAULT 0,
    CONSTRAINT uq_customer_orders_number UNIQUE (order_number),
    CONSTRAINT uq_customer_orders_idempotency UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_customer_orders_status CHECK (status IN
        ('ORDER_PLACED', 'ORDER_CONFIRMED', 'PICKING_IN_PROGRESS', 'PACKED', 'READY_FOR_DISPATCH', 'DELIVERY_ASSIGNED',
         'PICKED_UP', 'OUT_FOR_DELIVERY', 'ARRIVING_SOON', 'DELIVERED', 'DELIVERY_FAILED', 'RETURNED', 'CANCELLED')),
    CONSTRAINT ck_customer_orders_payment_method CHECK (payment_method IN ('COD', 'UPI', 'CARD')),
    CONSTRAINT ck_customer_orders_payment_status CHECK (payment_status IN ('PENDING', 'PAID', 'FAILED', 'PARTIALLY_REFUNDED', 'REFUNDED')),
    CONSTRAINT ck_customer_orders_delivery CHECK (
        delivery_type = 'EXPRESS'
        OR (delivery_type = 'STANDARD' AND delivery_slot_id IS NOT NULL AND delivery_date IS NOT NULL)),
    CONSTRAINT ck_customer_orders_amounts CHECK (items_total >= 0 AND discount_total >= 0 AND loyalty_discount >= 0
        AND delivery_fee >= 0 AND tax_total >= 0 AND grand_total >= 0),
    -- tax_total is the GST already contained in the prices, so it is not added again.
    CONSTRAINT ck_customer_orders_total CHECK (grand_total = items_total - discount_total - loyalty_discount + delivery_fee)
);
CREATE INDEX ix_customer_orders_user ON customer_orders (user_id, created_at DESC);
CREATE INDEX ix_customer_orders_store_status ON customer_orders (store_id, status, created_at DESC);
CREATE INDEX ix_customer_orders_slot ON customer_orders (delivery_slot_id, delivery_date);

CREATE TABLE order_items (
    id             uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id       uuid           NOT NULL REFERENCES customer_orders (id) ON DELETE CASCADE,
    variant_id     uuid           NOT NULL REFERENCES product_variants (id),
    product_name   varchar(200)   NOT NULL,
    variant_name   varchar(80)    NOT NULL,
    sku            varchar(40)    NOT NULL,
    hsn_code       varchar(8),
    quantity       numeric(12, 3) NOT NULL,
    picked_quantity numeric(12, 3),
    mrp            numeric(12, 2) NOT NULL,
    unit_price     numeric(12, 2) NOT NULL,
    discount       numeric(12, 2) NOT NULL DEFAULT 0,
    gst_rate       numeric(5, 2)  NOT NULL,
    tax_amount     numeric(12, 2) NOT NULL,
    line_total     numeric(12, 2) NOT NULL,
    CONSTRAINT uq_order_items_variant UNIQUE (order_id, variant_id),
    CONSTRAINT ck_order_items_quantity CHECK (quantity > 0 AND picked_quantity BETWEEN 0 AND quantity),
    CONSTRAINT ck_order_items_amounts CHECK (unit_price >= 0 AND discount >= 0 AND tax_amount >= 0 AND line_total >= 0)
);
CREATE INDEX ix_order_items_variant ON order_items (variant_id);

CREATE TABLE order_status_history (
    id          bigint      PRIMARY KEY GENERATED ALWAYS AS IDENTITY,
    order_id    uuid        NOT NULL REFERENCES customer_orders (id),
    from_status varchar(30),
    to_status   varchar(30) NOT NULL,
    note        varchar(300),
    created_at  timestamptz NOT NULL DEFAULT now(),
    created_by  uuid        REFERENCES users (id)
);
CREATE INDEX ix_order_status_history_order ON order_status_history (order_id, created_at);

CREATE TABLE coupon_redemptions (
    id         uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    coupon_id  uuid           NOT NULL REFERENCES coupons (id),
    user_id    uuid           NOT NULL REFERENCES users (id),
    order_id   uuid           NOT NULL REFERENCES customer_orders (id),
    discount   numeric(12, 2) NOT NULL,
    created_at timestamptz    NOT NULL DEFAULT now(),
    CONSTRAINT uq_coupon_redemptions_order UNIQUE (order_id),
    CONSTRAINT ck_coupon_redemptions_discount CHECK (discount >= 0)
);
CREATE INDEX ix_coupon_redemptions_coupon_user ON coupon_redemptions (coupon_id, user_id);

CREATE TABLE order_issues (
    id            uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    order_item_id uuid           NOT NULL REFERENCES order_items (id),
    issue_type    varchar(20)    NOT NULL,
    quantity      numeric(12, 3) NOT NULL,
    description   varchar(500),
    photo_key     varchar(300),
    status        varchar(20)    NOT NULL DEFAULT 'OPEN',
    resolution    varchar(500),
    created_at    timestamptz    NOT NULL DEFAULT now(),
    updated_at    timestamptz    NOT NULL DEFAULT now(),
    created_by    uuid           REFERENCES users (id),
    updated_by    uuid           REFERENCES users (id),
    version       bigint         NOT NULL DEFAULT 0,
    CONSTRAINT ck_order_issues_type CHECK (issue_type IN ('MISSING', 'DAMAGED', 'EXPIRED', 'WRONG_ITEM')),
    CONSTRAINT ck_order_issues_status CHECK (status IN ('OPEN', 'APPROVED', 'REJECTED')),
    CONSTRAINT ck_order_issues_quantity CHECK (quantity > 0)
);
CREATE INDEX ix_order_issues_item ON order_issues (order_item_id);
CREATE INDEX ix_order_issues_open ON order_issues (created_at) WHERE status = 'OPEN';

CREATE TABLE loyalty_transactions (
    id               bigint       PRIMARY KEY GENERATED ALWAYS AS IDENTITY,
    user_id          uuid         NOT NULL REFERENCES customer_profiles (user_id),
    order_id         uuid         REFERENCES customer_orders (id),
    transaction_type varchar(20)  NOT NULL,
    points           integer      NOT NULL,
    balance_after    integer      NOT NULL,
    description      varchar(200),
    created_at       timestamptz  NOT NULL DEFAULT now(),
    created_by       uuid         REFERENCES users (id),
    CONSTRAINT ck_loyalty_transactions_type CHECK (transaction_type IN ('EARN', 'REDEEM', 'EXPIRE', 'REFERRAL', 'ADJUST', 'REVERSE')),
    CONSTRAINT ck_loyalty_transactions_points CHECK (points <> 0 AND balance_after >= 0)
);
CREATE INDEX ix_loyalty_transactions_user ON loyalty_transactions (user_id, created_at DESC);
CREATE INDEX ix_loyalty_transactions_order ON loyalty_transactions (order_id);
