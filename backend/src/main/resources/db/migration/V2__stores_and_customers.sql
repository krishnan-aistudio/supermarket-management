-- Stores and customer data.

CREATE TABLE stores (
    id            uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    code          varchar(20)  NOT NULL,
    name          varchar(120) NOT NULL,
    gstin         varchar(15),
    fssai_number  varchar(14),
    phone         varchar(16),
    address_line1 varchar(200) NOT NULL,
    address_line2 varchar(200),
    city          varchar(80)  NOT NULL,
    state_code    char(2)      NOT NULL,
    pincode       char(6)      NOT NULL,
    latitude      numeric(9, 6) NOT NULL,
    longitude     numeric(9, 6) NOT NULL,
    active        boolean      NOT NULL DEFAULT true,
    created_at    timestamptz  NOT NULL DEFAULT now(),
    updated_at    timestamptz  NOT NULL DEFAULT now(),
    created_by    uuid         REFERENCES users (id),
    updated_by    uuid         REFERENCES users (id),
    version       bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_stores_code UNIQUE (code),
    CONSTRAINT ck_stores_pincode CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    CONSTRAINT ck_stores_gstin CHECK (gstin ~ '^[0-9]{2}[A-Z0-9]{13}$'),
    CONSTRAINT ck_stores_location CHECK (latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180)
);

CREATE TABLE customer_profiles (
    user_id                uuid         PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE,
    household_size         smallint,
    dietary_preference     varchar(20)  NOT NULL DEFAULT 'NONE',
    allergies              text[]       NOT NULL DEFAULT '{}',
    substitution_policy    varchar(20)  NOT NULL DEFAULT 'ASK',
    marketing_opt_in       boolean      NOT NULL DEFAULT false,
    referral_code          varchar(12)  NOT NULL,
    loyalty_points_balance integer      NOT NULL DEFAULT 0,
    created_at             timestamptz  NOT NULL DEFAULT now(),
    updated_at             timestamptz  NOT NULL DEFAULT now(),
    created_by             uuid         REFERENCES users (id),
    updated_by             uuid         REFERENCES users (id),
    version                bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_customer_profiles_referral UNIQUE (referral_code),
    CONSTRAINT ck_customer_profiles_household CHECK (household_size BETWEEN 1 AND 30),
    CONSTRAINT ck_customer_profiles_diet CHECK (dietary_preference IN ('NONE', 'VEGETARIAN', 'EGGETARIAN', 'VEGAN', 'JAIN')),
    CONSTRAINT ck_customer_profiles_substitution CHECK (substitution_policy IN ('ASK', 'ALLOW', 'NEVER')),
    CONSTRAINT ck_customer_profiles_points CHECK (loyalty_points_balance >= 0)
);

CREATE TABLE customer_addresses (
    id                    uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id               uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    label                 varchar(40)  NOT NULL,
    recipient_name        varchar(120) NOT NULL,
    recipient_phone       varchar(16)  NOT NULL,
    line1                 varchar(200) NOT NULL,
    line2                 varchar(200),
    landmark              varchar(120),
    city                  varchar(80)  NOT NULL,
    state                 varchar(80)  NOT NULL,
    pincode               char(6)      NOT NULL,
    latitude              numeric(9, 6),
    longitude             numeric(9, 6),
    delivery_instructions varchar(300),
    is_default            boolean      NOT NULL DEFAULT false,
    created_at            timestamptz  NOT NULL DEFAULT now(),
    updated_at            timestamptz  NOT NULL DEFAULT now(),
    created_by            uuid         REFERENCES users (id),
    updated_by            uuid         REFERENCES users (id),
    version               bigint       NOT NULL DEFAULT 0,
    CONSTRAINT ck_customer_addresses_pincode CHECK (pincode ~ '^[1-9][0-9]{5}$'),
    CONSTRAINT ck_customer_addresses_location CHECK (
        (latitude IS NULL AND longitude IS NULL)
        OR (latitude IS NOT NULL AND longitude IS NOT NULL
            AND latitude BETWEEN -90 AND 90 AND longitude BETWEEN -180 AND 180))
);
CREATE INDEX ix_customer_addresses_user ON customer_addresses (user_id);
CREATE UNIQUE INDEX uq_customer_addresses_default ON customer_addresses (user_id) WHERE is_default;

CREATE TABLE referrals (
    id               uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    referrer_id      uuid        NOT NULL REFERENCES users (id),
    referred_user_id uuid        NOT NULL REFERENCES users (id),
    status           varchar(20) NOT NULL DEFAULT 'PENDING',
    rewarded_at      timestamptz,
    created_at       timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_referrals_referred UNIQUE (referred_user_id),
    CONSTRAINT ck_referrals_not_self CHECK (referrer_id <> referred_user_id),
    CONSTRAINT ck_referrals_status CHECK (status IN ('PENDING', 'REWARDED', 'EXPIRED'))
);
CREATE INDEX ix_referrals_referrer ON referrals (referrer_id);
