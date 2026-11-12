CREATE TABLE department (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name        varchar(80) NOT NULL UNIQUE,
  active      boolean NOT NULL DEFAULT true,
  created_at  timestamptz NOT NULL DEFAULT now(),
  updated_at  timestamptz NOT NULL DEFAULT now()
);
SELECT add_updated_at_trigger('department');

CREATE TABLE app_user (
  id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  email                citext NOT NULL UNIQUE,
  password_hash        varchar(100),
  full_name            varchar(120) NOT NULL,
  phone                varchar(40),
  role                 varchar(20) NOT NULL CHECK (role IN ('FOUNDER','EMPLOYEE','GROWTH_PARTNER')),
  access_level         varchar(20) CHECK (access_level IN ('STANDARD','EXECUTIVE')),
  status               varchar(24) NOT NULL CHECK (status IN ('INVITED','PENDING_VERIFICATION','ACTIVE','SUSPENDED','DEACTIVATED')),
  email_verified_at    timestamptz,
  must_change_password boolean NOT NULL DEFAULT false,
  failed_login_count   int NOT NULL DEFAULT 0 CHECK (failed_login_count >= 0),
  locked_until         timestamptz,
  last_login_at        timestamptz,
  password_changed_at  timestamptz,
  permissions_version  int NOT NULL DEFAULT 1,
  deactivated_at       timestamptz,
  version              int NOT NULL DEFAULT 0,
  created_at           timestamptz NOT NULL DEFAULT now(),
  updated_at           timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_access_level_matches_role CHECK (
    (role = 'EMPLOYEE' AND access_level IS NOT NULL) OR (role <> 'EMPLOYEE' AND access_level IS NULL)),
  CONSTRAINT chk_active_requires_verified CHECK (status <> 'ACTIVE' OR email_verified_at IS NOT NULL),
  CONSTRAINT chk_password_unless_invited CHECK (status = 'INVITED' OR password_hash IS NOT NULL)
);
CREATE UNIQUE INDEX uq_single_founder ON app_user ((role)) WHERE role = 'FOUNDER';
CREATE INDEX idx_app_user_role_status ON app_user (role, status);
SELECT add_updated_at_trigger('app_user');

CREATE TABLE permission (
  code              varchar(60) PRIMARY KEY,
  permission_group  char(1) NOT NULL CHECK (permission_group IN ('F','E','S','G')),
  description       varchar(200) NOT NULL,
  founder_only      boolean NOT NULL
);

CREATE TABLE profile_permission (
  profile_key      varchar(30) NOT NULL CHECK (profile_key IN ('FOUNDER','EMPLOYEE_EXECUTIVE','EMPLOYEE_STANDARD','GROWTH_PARTNER')),
  permission_code  varchar(60) NOT NULL REFERENCES permission(code),
  PRIMARY KEY (profile_key, permission_code)
);

CREATE TABLE user_permission_grant (
  user_id          uuid NOT NULL REFERENCES app_user(id),
  permission_code  varchar(60) NOT NULL REFERENCES permission(code),
  granted_by       uuid NOT NULL REFERENCES app_user(id),
  granted_at       timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, permission_code)
);

CREATE OR REPLACE FUNCTION check_permission_grant() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF (SELECT founder_only FROM permission WHERE code = NEW.permission_code) THEN
    RAISE EXCEPTION 'Founder-only permission % cannot be granted', NEW.permission_code USING ERRCODE = 'check_violation';
  END IF;
  IF (SELECT role FROM app_user WHERE id = NEW.user_id) <> 'EMPLOYEE' THEN
    RAISE EXCEPTION 'Individual permissions can only be granted to employees' USING ERRCODE = 'check_violation';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER trg_check_permission_grant BEFORE INSERT OR UPDATE ON user_permission_grant
  FOR EACH ROW EXECUTE FUNCTION check_permission_grant();

CREATE TABLE invitation (
  id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  email          citext NOT NULL,
  full_name      varchar(120) NOT NULL,
  role           varchar(20) NOT NULL CHECK (role IN ('EMPLOYEE','GROWTH_PARTNER')),
  access_level   varchar(20) CHECK (access_level IN ('STANDARD','EXECUTIVE')),
  designation    varchar(80),
  department_id  uuid REFERENCES department(id),
  token_hash     char(64) NOT NULL UNIQUE,
  expires_at     timestamptz NOT NULL,
  consumed_at    timestamptz,
  revoked_at     timestamptz,
  invited_by     uuid REFERENCES app_user(id),
  user_id        uuid REFERENCES app_user(id),
  created_at     timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_invitation_access CHECK ((role = 'EMPLOYEE') = (access_level IS NOT NULL))
);
CREATE UNIQUE INDEX uq_open_invitation_per_email ON invitation (email) WHERE consumed_at IS NULL AND revoked_at IS NULL;

CREATE TABLE refresh_token (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         uuid NOT NULL REFERENCES app_user(id),
  family_id       uuid NOT NULL,
  token_hash      char(64) NOT NULL UNIQUE,
  issued_at       timestamptz NOT NULL DEFAULT now(),
  expires_at      timestamptz NOT NULL,
  last_used_at    timestamptz,
  revoked_at      timestamptz,
  revoke_reason   varchar(40),
  replaced_by_id  uuid REFERENCES refresh_token(id),
  user_agent      varchar(300),
  ip_hash         char(64)
);
CREATE INDEX idx_refresh_token_user ON refresh_token (user_id, revoked_at);
CREATE INDEX idx_refresh_token_family ON refresh_token (family_id);

CREATE TABLE password_reset_token (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id     uuid NOT NULL REFERENCES app_user(id),
  token_hash  char(64) NOT NULL UNIQUE,
  expires_at  timestamptz NOT NULL,
  used_at     timestamptz,
  created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE email_verification_token (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id     uuid NOT NULL REFERENCES app_user(id),
  email       citext NOT NULL,
  token_hash  char(64) NOT NULL UNIQUE,
  expires_at  timestamptz NOT NULL,
  used_at     timestamptz,
  created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE otp_challenge (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id      uuid NOT NULL REFERENCES app_user(id),
  purpose      varchar(30) NOT NULL CHECK (purpose IN ('LOGIN','OWNERSHIP_TRANSFER')),
  code_hash    char(64) NOT NULL,
  expires_at   timestamptz NOT NULL,
  attempts     int NOT NULL DEFAULT 0 CHECK (attempts BETWEEN 0 AND 5),
  consumed_at  timestamptz,
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_otp_user ON otp_challenge (user_id, created_at DESC);

CREATE TABLE known_device (
  id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id        uuid NOT NULL REFERENCES app_user(id),
  device_hash    char(64) NOT NULL,
  first_seen_at  timestamptz NOT NULL DEFAULT now(),
  last_seen_at   timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, device_hash)
);
