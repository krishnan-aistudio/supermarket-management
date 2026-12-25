-- What the delivery partner app, assignment and live tracking need beyond the original tables.

CREATE SEQUENCE delivery_partner_code_seq;

-- Where a partner works. Without any rows they deliver everywhere.
CREATE TABLE delivery_partner_zones (
    partner_id uuid NOT NULL REFERENCES delivery_partners (id) ON DELETE CASCADE,
    zone_id    uuid NOT NULL REFERENCES delivery_zones (id) ON DELETE CASCADE,
    PRIMARY KEY (partner_id, zone_id)
);
CREATE INDEX ix_delivery_partner_zones_zone ON delivery_partner_zones (zone_id);

-- How a store hands out deliveries. Without a row the defaults below apply. Partners see earnings only when they are set.
CREATE TABLE dispatch_settings (
    store_id        uuid           PRIMARY KEY REFERENCES stores (id),
    automatic       boolean        NOT NULL DEFAULT true,
    offer_seconds   integer        NOT NULL DEFAULT 60,
    base_earning    numeric(10, 2),
    earning_per_km  numeric(10, 2),
    created_at      timestamptz    NOT NULL DEFAULT now(),
    updated_at      timestamptz    NOT NULL DEFAULT now(),
    created_by      uuid           REFERENCES users (id),
    updated_by      uuid           REFERENCES users (id),
    version         bigint         NOT NULL DEFAULT 0,
    CONSTRAINT ck_dispatch_settings_offer CHECK (offer_seconds BETWEEN 20 AND 900),
    CONSTRAINT ck_dispatch_settings_earning CHECK (base_earning >= 0 AND earning_per_km >= 0)
);

-- The customer reads the hand-over code in the app, so it is worked out from a secret instead of being kept as a hash.
ALTER TABLE delivery_assignments DROP COLUMN delivery_otp_hash;
-- The time of arrival is worked out from the latest position whenever someone asks.
ALTER TABLE delivery_assignments DROP COLUMN estimated_arrival_at;
ALTER TABLE delivery_assignments RENAME COLUMN delivery_otp_attempts TO code_attempts;
ALTER TABLE delivery_assignments
    ADD COLUMN load_kg numeric(7, 2) NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_delivery_assignments_load CHECK (load_kg >= 0);
CREATE INDEX ix_delivery_assignments_expiry ON delivery_assignments (offer_expires_at) WHERE status = 'OFFERED';

-- Firebase now addresses an app by its installation instead of by a token.
ALTER TABLE device_tokens RENAME COLUMN fcm_token TO installation_id;
ALTER TABLE device_tokens RENAME CONSTRAINT uq_device_tokens_token TO uq_device_tokens_installation;

-- SKIPPED: there was no device to send it to, or push messages are not set up.
ALTER TABLE notifications DROP CONSTRAINT ck_notifications_status;
ALTER TABLE notifications ADD CONSTRAINT ck_notifications_status CHECK (status IN ('PENDING', 'SENT', 'FAILED', 'SKIPPED'));
