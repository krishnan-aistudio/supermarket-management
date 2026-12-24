-- Delivery configuration and fleet. Assignments come after orders, in V7.

CREATE TABLE delivery_zones (
    id                      uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    store_id                uuid           NOT NULL REFERENCES stores (id),
    name                    varchar(80)    NOT NULL,
    radius_km               numeric(6, 2),
    min_order_value         numeric(12, 2) NOT NULL DEFAULT 0,
    standard_fee            numeric(12, 2) NOT NULL DEFAULT 0,
    free_delivery_threshold numeric(12, 2),
    express_enabled         boolean        NOT NULL DEFAULT false,
    express_fee             numeric(12, 2) NOT NULL DEFAULT 0,
    active                  boolean        NOT NULL DEFAULT true,
    created_at              timestamptz    NOT NULL DEFAULT now(),
    updated_at              timestamptz    NOT NULL DEFAULT now(),
    created_by              uuid           REFERENCES users (id),
    updated_by              uuid           REFERENCES users (id),
    version                 bigint         NOT NULL DEFAULT 0,
    CONSTRAINT uq_delivery_zones_name UNIQUE (store_id, name),
    CONSTRAINT ck_delivery_zones_amounts CHECK (min_order_value >= 0 AND standard_fee >= 0 AND express_fee >= 0
        AND free_delivery_threshold >= 0 AND radius_km > 0)
);

CREATE TABLE delivery_zone_pincodes (
    zone_id uuid    NOT NULL REFERENCES delivery_zones (id) ON DELETE CASCADE,
    pincode char(6) NOT NULL,
    PRIMARY KEY (zone_id, pincode),
    CONSTRAINT ck_delivery_zone_pincodes CHECK (pincode ~ '^[1-9][0-9]{5}$')
);
CREATE INDEX ix_delivery_zone_pincodes_pincode ON delivery_zone_pincodes (pincode);

-- Weekly slot pattern.
CREATE TABLE delivery_slots (
    id             uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    zone_id        uuid        NOT NULL REFERENCES delivery_zones (id),
    day_of_week    smallint    NOT NULL,
    starts_at      time        NOT NULL,
    ends_at        time        NOT NULL,
    cutoff_minutes integer     NOT NULL DEFAULT 60,
    max_orders     integer     NOT NULL,
    active         boolean     NOT NULL DEFAULT true,
    created_at     timestamptz NOT NULL DEFAULT now(),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    created_by     uuid        REFERENCES users (id),
    updated_by     uuid        REFERENCES users (id),
    version        bigint      NOT NULL DEFAULT 0,
    CONSTRAINT uq_delivery_slots UNIQUE (zone_id, day_of_week, starts_at),
    CONSTRAINT ck_delivery_slots_day CHECK (day_of_week BETWEEN 1 AND 7),
    CONSTRAINT ck_delivery_slots_times CHECK (ends_at > starts_at AND cutoff_minutes >= 0),
    CONSTRAINT ck_delivery_slots_max CHECK (max_orders > 0)
);

-- One slot on one date. The check stops a slot from being overbooked by simultaneous checkouts.
CREATE TABLE delivery_slot_bookings (
    slot_id       uuid    NOT NULL REFERENCES delivery_slots (id),
    delivery_date date    NOT NULL,
    max_orders    integer NOT NULL,
    booked_orders integer NOT NULL DEFAULT 0,
    PRIMARY KEY (slot_id, delivery_date),
    CONSTRAINT ck_delivery_slot_bookings_capacity CHECK (booked_orders BETWEEN 0 AND max_orders)
);

CREATE TABLE delivery_partners (
    id                    uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id               uuid         NOT NULL REFERENCES users (id),
    store_id              uuid         NOT NULL REFERENCES stores (id),
    partner_code          varchar(20)  NOT NULL,
    photo_key             varchar(300),
    licence_number        varchar(30)  NOT NULL,
    licence_expires_on    date         NOT NULL,
    licence_document_key  varchar(300),
    status                varchar(20)  NOT NULL DEFAULT 'ACTIVE',
    on_duty               boolean      NOT NULL DEFAULT false,
    last_latitude         numeric(9, 6),
    last_longitude        numeric(9, 6),
    last_location_at      timestamptz,
    max_active_deliveries smallint     NOT NULL DEFAULT 3,
    created_at            timestamptz  NOT NULL DEFAULT now(),
    updated_at            timestamptz  NOT NULL DEFAULT now(),
    created_by            uuid         REFERENCES users (id),
    updated_by            uuid         REFERENCES users (id),
    version               bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_delivery_partners_user UNIQUE (user_id),
    CONSTRAINT uq_delivery_partners_code UNIQUE (partner_code),
    CONSTRAINT uq_delivery_partners_licence UNIQUE (licence_number),
    CONSTRAINT ck_delivery_partners_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT ck_delivery_partners_duty CHECK (NOT on_duty OR status = 'ACTIVE'),
    CONSTRAINT ck_delivery_partners_load CHECK (max_active_deliveries > 0)
);
CREATE INDEX ix_delivery_partners_available ON delivery_partners (store_id) WHERE on_duty;

CREATE TABLE delivery_vehicles (
    id                  uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    partner_id          uuid          REFERENCES delivery_partners (id),
    vehicle_type        varchar(20)   NOT NULL,
    registration_number varchar(15),
    capacity_kg         numeric(7, 2) NOT NULL,
    active              boolean       NOT NULL DEFAULT true,
    created_at          timestamptz   NOT NULL DEFAULT now(),
    updated_at          timestamptz   NOT NULL DEFAULT now(),
    created_by          uuid          REFERENCES users (id),
    updated_by          uuid          REFERENCES users (id),
    version             bigint        NOT NULL DEFAULT 0,
    CONSTRAINT uq_delivery_vehicles_registration UNIQUE (registration_number),
    CONSTRAINT ck_delivery_vehicles_type CHECK (vehicle_type IN ('BICYCLE', 'MOTORCYCLE', 'SCOOTER', 'THREE_WHEELER', 'VAN')),
    CONSTRAINT ck_delivery_vehicles_registration CHECK (vehicle_type = 'BICYCLE' OR registration_number IS NOT NULL),
    CONSTRAINT ck_delivery_vehicles_capacity CHECK (capacity_kg > 0)
);
CREATE UNIQUE INDEX uq_delivery_vehicles_active_partner ON delivery_vehicles (partner_id) WHERE active;
