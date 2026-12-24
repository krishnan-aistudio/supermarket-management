-- What the storefront and stock screens need beyond the original catalogue tables.

-- India requires a vegetarian or non-vegetarian mark on packed food. NULL means not a food.
ALTER TABLE products ADD COLUMN food_type varchar(10);
ALTER TABLE products ADD CONSTRAINT ck_products_food_type CHECK (food_type IN ('VEGAN', 'VEG', 'EGG', 'NON_VEG'));

-- The storefront lists newest and cheapest first, and the home page looks up offers.
CREATE INDEX ix_products_live ON products (created_at DESC) WHERE status = 'ACTIVE';
CREATE INDEX ix_product_variants_offer ON product_variants (product_id) WHERE active AND selling_price < mrp;

-- One brand name, however it is capitalised, so that imports cannot create near-duplicates.
CREATE UNIQUE INDEX uq_brands_name ON brands (lower(name));

-- Numbers may be skipped when a transaction rolls back, which is fine for purchase orders.
CREATE SEQUENCE purchase_order_number_seq;

ALTER TABLE purchase_order_items ADD CONSTRAINT ck_purchase_order_items_received
    CHECK (received_quantity <= ordered_quantity);
