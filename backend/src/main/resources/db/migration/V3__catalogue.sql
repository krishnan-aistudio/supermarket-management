-- Product catalogue. Price, SKU and barcode live on the variant: every product has at least one.

CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE categories (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    parent_id  uuid         REFERENCES categories (id),
    name       varchar(80)  NOT NULL,
    slug       varchar(100) NOT NULL,
    image_key  varchar(300),
    sort_order integer      NOT NULL DEFAULT 0,
    active     boolean      NOT NULL DEFAULT true,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    created_by uuid         REFERENCES users (id),
    updated_by uuid         REFERENCES users (id),
    version    bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_categories_slug UNIQUE (slug),
    CONSTRAINT ck_categories_parent CHECK (parent_id <> id)
);
CREATE INDEX ix_categories_parent ON categories (parent_id);

CREATE TABLE brands (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    name       varchar(80)  NOT NULL,
    slug       varchar(100) NOT NULL,
    logo_key   varchar(300),
    active     boolean      NOT NULL DEFAULT true,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    created_by uuid         REFERENCES users (id),
    updated_by uuid         REFERENCES users (id),
    version    bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_brands_slug UNIQUE (slug)
);

CREATE TABLE products (
    id           uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    category_id  uuid          NOT NULL REFERENCES categories (id),
    brand_id     uuid          REFERENCES brands (id),
    name         varchar(200)  NOT NULL,
    slug         varchar(220)  NOT NULL,
    description  text,
    hsn_code     varchar(8),
    gst_rate     numeric(5, 2) NOT NULL,
    cess_rate    numeric(5, 2) NOT NULL DEFAULT 0,
    track_expiry boolean       NOT NULL DEFAULT false,
    status       varchar(20)   NOT NULL DEFAULT 'DRAFT',
    created_at   timestamptz   NOT NULL DEFAULT now(),
    updated_at   timestamptz   NOT NULL DEFAULT now(),
    created_by   uuid          REFERENCES users (id),
    updated_by   uuid          REFERENCES users (id),
    version      bigint        NOT NULL DEFAULT 0,
    CONSTRAINT uq_products_slug UNIQUE (slug),
    CONSTRAINT ck_products_gst CHECK (gst_rate BETWEEN 0 AND 100 AND cess_rate BETWEEN 0 AND 500),
    CONSTRAINT ck_products_hsn CHECK (hsn_code ~ '^[0-9]{4,8}$'),
    CONSTRAINT ck_products_status CHECK (status IN ('DRAFT', 'ACTIVE', 'INACTIVE'))
);
CREATE INDEX ix_products_category ON products (category_id, status);
CREATE INDEX ix_products_brand ON products (brand_id);
CREATE INDEX ix_products_name_trgm ON products USING gin (lower(name) gin_trgm_ops);

CREATE TABLE product_variants (
    id             uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    product_id     uuid           NOT NULL REFERENCES products (id),
    name           varchar(80)    NOT NULL,
    sku            varchar(40)    NOT NULL,
    barcode        varchar(32),
    unit           varchar(10)    NOT NULL,
    unit_quantity  numeric(12, 3) NOT NULL,
    -- True for loose goods, which are sold in fractions of the unit (1.250 kg of onions).
    sold_by_weight boolean        NOT NULL DEFAULT false,
    weight_grams   integer,
    mrp            numeric(12, 2) NOT NULL,
    selling_price  numeric(12, 2) NOT NULL,
    max_per_order  numeric(12, 3),
    is_default     boolean        NOT NULL DEFAULT false,
    active         boolean        NOT NULL DEFAULT true,
    created_at     timestamptz    NOT NULL DEFAULT now(),
    updated_at     timestamptz    NOT NULL DEFAULT now(),
    created_by     uuid           REFERENCES users (id),
    updated_by     uuid           REFERENCES users (id),
    version        bigint         NOT NULL DEFAULT 0,
    CONSTRAINT uq_product_variants_sku UNIQUE (sku),
    CONSTRAINT uq_product_variants_barcode UNIQUE (barcode),
    CONSTRAINT ck_product_variants_unit CHECK (unit IN ('KG', 'GRAM', 'LITRE', 'ML', 'PACKET', 'PIECE')),
    CONSTRAINT ck_product_variants_quantity CHECK (unit_quantity > 0 AND max_per_order > 0 AND weight_grams > 0),
    -- Selling above MRP is illegal in India.
    CONSTRAINT ck_product_variants_price CHECK (selling_price >= 0 AND mrp > 0 AND selling_price <= mrp)
);
CREATE INDEX ix_product_variants_product ON product_variants (product_id);
CREATE UNIQUE INDEX uq_product_variants_default ON product_variants (product_id) WHERE is_default;

CREATE TABLE product_images (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    product_id uuid         NOT NULL REFERENCES products (id) ON DELETE CASCADE,
    variant_id uuid         REFERENCES product_variants (id) ON DELETE CASCADE,
    object_key varchar(300) NOT NULL,
    alt_text   varchar(200),
    sort_order integer      NOT NULL DEFAULT 0,
    created_at timestamptz  NOT NULL DEFAULT now(),
    created_by uuid         REFERENCES users (id),
    CONSTRAINT uq_product_images_key UNIQUE (object_key)
);
CREATE INDEX ix_product_images_product ON product_images (product_id, sort_order);
CREATE INDEX ix_product_images_variant ON product_images (variant_id);

CREATE TABLE banners (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    title      varchar(120) NOT NULL,
    image_key  varchar(300) NOT NULL,
    link_type  varchar(20)  NOT NULL DEFAULT 'NONE',
    link_value varchar(300),
    sort_order integer      NOT NULL DEFAULT 0,
    starts_at  timestamptz  NOT NULL,
    ends_at    timestamptz  NOT NULL,
    active     boolean      NOT NULL DEFAULT true,
    created_at timestamptz  NOT NULL DEFAULT now(),
    updated_at timestamptz  NOT NULL DEFAULT now(),
    created_by uuid         REFERENCES users (id),
    updated_by uuid         REFERENCES users (id),
    version    bigint       NOT NULL DEFAULT 0,
    CONSTRAINT ck_banners_link CHECK (link_type IN ('NONE', 'CATEGORY', 'PRODUCT', 'OFFER', 'URL')),
    CONSTRAINT ck_banners_period CHECK (ends_at > starts_at)
);
