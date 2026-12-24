-- Identity: users, roles, permissions, sessions.

CREATE TABLE users (
    id                uuid         PRIMARY KEY DEFAULT gen_random_uuid(),
    phone             varchar(16)  NOT NULL,
    full_name         varchar(120),
    email             varchar(254),
    email_verified_at timestamptz,
    password_hash     varchar(100),
    status            varchar(20)  NOT NULL DEFAULT 'ACTIVE',
    last_login_at     timestamptz,
    created_at        timestamptz  NOT NULL DEFAULT now(),
    updated_at        timestamptz  NOT NULL DEFAULT now(),
    created_by        uuid         REFERENCES users (id),
    updated_by        uuid         REFERENCES users (id),
    version           bigint       NOT NULL DEFAULT 0,
    CONSTRAINT uq_users_phone UNIQUE (phone),
    CONSTRAINT ck_users_phone_e164 CHECK (phone ~ '^\+[1-9][0-9]{7,14}$'),
    CONSTRAINT ck_users_email_lower CHECK (email = lower(email)),
    CONSTRAINT ck_users_email_verified CHECK (email_verified_at IS NULL OR email IS NOT NULL),
    CONSTRAINT ck_users_status CHECK (status IN ('ACTIVE', 'DISABLED'))
);
-- Only a verified address is reserved, so nobody can block someone else's email by typing it in first.
CREATE UNIQUE INDEX uq_users_verified_email ON users (email) WHERE email_verified_at IS NOT NULL;

CREATE TABLE roles (
    id                     smallint     PRIMARY KEY GENERATED ALWAYS AS IDENTITY,
    code                   varchar(40)  NOT NULL,
    name                   varchar(80)  NOT NULL,
    description            varchar(255) NOT NULL,
    -- May someone holding this role sign in with a mobile OTP alone?
    otp_login_allowed      boolean      NOT NULL DEFAULT false,
    -- Must a password sign-in be followed by a mobile OTP?
    second_factor_required boolean      NOT NULL DEFAULT false,
    CONSTRAINT uq_roles_code UNIQUE (code)
);

CREATE TABLE permissions (
    id          smallint     PRIMARY KEY GENERATED ALWAYS AS IDENTITY,
    code        varchar(60)  NOT NULL,
    description varchar(255) NOT NULL,
    CONSTRAINT uq_permissions_code UNIQUE (code)
);

CREATE TABLE role_permissions (
    role_id       smallint NOT NULL REFERENCES roles (id) ON DELETE CASCADE,
    permission_id smallint NOT NULL REFERENCES permissions (id) ON DELETE CASCADE,
    PRIMARY KEY (role_id, permission_id)
);
CREATE INDEX ix_role_permissions_permission ON role_permissions (permission_id);

CREATE TABLE user_roles (
    user_id uuid     NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    role_id smallint NOT NULL REFERENCES roles (id),
    PRIMARY KEY (user_id, role_id)
);
CREATE INDEX ix_user_roles_role ON user_roles (role_id);

-- One row per signed-in device. Revoking it invalidates that device's access and refresh tokens at once.
CREATE TABLE auth_sessions (
    id             uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        uuid        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at     timestamptz NOT NULL DEFAULT now(),
    expires_at     timestamptz NOT NULL,
    revoked_at     timestamptz,
    revoked_reason varchar(40),
    ip_address     varchar(45),
    user_agent     varchar(255)
);
CREATE INDEX ix_auth_sessions_user_live ON auth_sessions (user_id) WHERE revoked_at IS NULL;
CREATE INDEX ix_auth_sessions_expires ON auth_sessions (expires_at);

CREATE TABLE refresh_tokens (
    id         uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    session_id uuid        NOT NULL REFERENCES auth_sessions (id) ON DELETE CASCADE,
    token_hash char(64)    NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    used_at    timestamptz,
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);
CREATE INDEX ix_refresh_tokens_session ON refresh_tokens (session_id);
