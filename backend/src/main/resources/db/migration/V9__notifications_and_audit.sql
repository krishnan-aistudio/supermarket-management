-- Notifications, push tokens, the audit trail, and append-only protection for ledger tables.

CREATE TABLE device_tokens (
    id           uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id      uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    session_id   uuid         REFERENCES auth_sessions (id) ON DELETE CASCADE,
    app          varchar(20)  NOT NULL,
    fcm_token    varchar(512) NOT NULL,
    created_at   timestamptz  NOT NULL DEFAULT now(),
    last_seen_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_device_tokens_token UNIQUE (fcm_token),
    CONSTRAINT ck_device_tokens_app CHECK (app IN ('CUSTOMER_ANDROID', 'DELIVERY_ANDROID', 'WEB'))
);
CREATE INDEX ix_device_tokens_user ON device_tokens (user_id);
CREATE INDEX ix_device_tokens_session ON device_tokens (session_id);

CREATE TABLE notifications (
    id         uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    uuid         NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    category   varchar(30)  NOT NULL,
    title      varchar(150) NOT NULL,
    body       varchar(500) NOT NULL,
    data       jsonb        NOT NULL DEFAULT '{}',
    status     varchar(20)  NOT NULL DEFAULT 'PENDING',
    sent_at    timestamptz,
    read_at    timestamptz,
    created_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ck_notifications_category CHECK (category IN ('ORDER', 'DELIVERY', 'PAYMENT', 'OFFER', 'STOCK', 'SYSTEM')),
    CONSTRAINT ck_notifications_status CHECK (status IN ('PENDING', 'SENT', 'FAILED'))
);
CREATE INDEX ix_notifications_user ON notifications (user_id, created_at DESC);
CREATE INDEX ix_notifications_pending ON notifications (created_at) WHERE status = 'PENDING';

-- actor_user_id has no foreign key: the trail must outlive the account it describes.
CREATE TABLE audit_logs (
    id            bigint       PRIMARY KEY GENERATED ALWAYS AS IDENTITY,
    occurred_at   timestamptz  NOT NULL DEFAULT now(),
    actor_user_id uuid,
    action        varchar(60)  NOT NULL,
    outcome       varchar(10)  NOT NULL,
    entity_type   varchar(40),
    entity_id     varchar(64),
    ip_address    varchar(45),
    user_agent    varchar(255),
    request_id    varchar(64),
    details       jsonb        NOT NULL DEFAULT '{}',
    CONSTRAINT ck_audit_logs_outcome CHECK (outcome IN ('SUCCESS', 'FAILURE'))
);
CREATE INDEX ix_audit_logs_occurred ON audit_logs (occurred_at DESC);
CREATE INDEX ix_audit_logs_actor ON audit_logs (actor_user_id, occurred_at DESC);
CREATE INDEX ix_audit_logs_entity ON audit_logs (entity_type, entity_id);

CREATE FUNCTION reject_ledger_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME USING ERRCODE = 'integrity_constraint_violation';
END $$;

CREATE TRIGGER trg_audit_logs_append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON audit_logs
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();
CREATE TRIGGER trg_inventory_transactions_append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON inventory_transactions
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();
CREATE TRIGGER trg_order_status_history_append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON order_status_history
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();
CREATE TRIGGER trg_loyalty_transactions_append_only BEFORE UPDATE OR DELETE OR TRUNCATE ON loyalty_transactions
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_change();
