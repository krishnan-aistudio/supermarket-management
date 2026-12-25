-- Assignments, live location and proof of delivery.

CREATE TABLE delivery_assignments (
    id                    uuid           PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id              uuid           NOT NULL REFERENCES customer_orders (id),
    partner_id            uuid           NOT NULL REFERENCES delivery_partners (id),
    assignment_method     varchar(20)    NOT NULL,
    status                varchar(20)    NOT NULL DEFAULT 'OFFERED',
    offered_at            timestamptz    NOT NULL DEFAULT now(),
    offer_expires_at      timestamptz,
    responded_at          timestamptz,
    picked_up_at          timestamptz,
    ended_at              timestamptz,
    end_reason            varchar(300),
    estimated_arrival_at  timestamptz,
    distance_km           numeric(7, 2),
    delivery_otp_hash     varchar(100),
    delivery_otp_attempts smallint       NOT NULL DEFAULT 0,
    earning_amount        numeric(10, 2),
    created_at            timestamptz    NOT NULL DEFAULT now(),
    updated_at            timestamptz    NOT NULL DEFAULT now(),
    created_by            uuid           REFERENCES users (id),
    updated_by            uuid           REFERENCES users (id),
    version               bigint         NOT NULL DEFAULT 0,
    CONSTRAINT ck_delivery_assignments_method CHECK (assignment_method IN ('AUTOMATIC', 'MANUAL', 'REASSIGNMENT')),
    CONSTRAINT ck_delivery_assignments_status CHECK (status IN
        ('OFFERED', 'ACCEPTED', 'REJECTED', 'EXPIRED', 'REASSIGNED', 'COMPLETED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_delivery_assignments_amounts CHECK (earning_amount >= 0 AND distance_km >= 0)
);
-- An order can have only one live assignment, so two partners can never both hold it.
CREATE UNIQUE INDEX uq_delivery_assignments_live_order ON delivery_assignments (order_id) WHERE status IN ('OFFERED', 'ACCEPTED');
CREATE INDEX ix_delivery_assignments_order ON delivery_assignments (order_id);
CREATE INDEX ix_delivery_assignments_partner ON delivery_assignments (partner_id, status, created_at DESC);

-- High volume. Phase 4 adds the job that deletes old rows, to protect partner and customer privacy.
CREATE TABLE delivery_location_history (
    id              bigint        PRIMARY KEY GENERATED ALWAYS AS IDENTITY,
    partner_id      uuid          NOT NULL REFERENCES delivery_partners (id),
    assignment_id   uuid          REFERENCES delivery_assignments (id),
    latitude        numeric(9, 6) NOT NULL,
    longitude       numeric(9, 6) NOT NULL,
    accuracy_metres numeric(7, 1),
    speed_mps       numeric(5, 1),
    heading_degrees numeric(4, 1),
    recorded_at     timestamptz   NOT NULL,
    received_at     timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT ck_delivery_location_range CHECK (latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180)
);
CREATE INDEX ix_delivery_location_assignment ON delivery_location_history (assignment_id, recorded_at DESC);
CREATE INDEX ix_delivery_location_partner ON delivery_location_history (partner_id, recorded_at DESC);
CREATE INDEX ix_delivery_location_received ON delivery_location_history USING brin (received_at);

CREATE TABLE delivery_proof (
    id            uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    assignment_id uuid          NOT NULL REFERENCES delivery_assignments (id),
    proof_type    varchar(20)   NOT NULL,
    object_key    varchar(300),
    latitude      numeric(9, 6),
    longitude     numeric(9, 6),
    captured_at   timestamptz   NOT NULL DEFAULT now(),
    created_by    uuid          REFERENCES users (id),
    CONSTRAINT uq_delivery_proof_type UNIQUE (assignment_id, proof_type),
    CONSTRAINT ck_delivery_proof_type CHECK (proof_type IN ('OTP', 'PHOTO', 'SIGNATURE')),
    CONSTRAINT ck_delivery_proof_object CHECK (proof_type = 'OTP' OR object_key IS NOT NULL)
);
