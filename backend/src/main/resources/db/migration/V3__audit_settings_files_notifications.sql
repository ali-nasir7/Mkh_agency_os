CREATE TABLE audit_log (
  id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  occurred_at    timestamptz NOT NULL DEFAULT now(),
  actor_user_id  uuid REFERENCES app_user(id),
  actor_profile  varchar(30),
  action         varchar(80) NOT NULL,
  entity_type    varchar(60),
  entity_id      varchar(64),
  request_id     varchar(64),
  ip_hash        char(64),
  user_agent     varchar(300),
  before_data    jsonb,
  after_data     jsonb
);
CREATE INDEX idx_audit_entity ON audit_log (entity_type, entity_id);
CREATE INDEX idx_audit_actor ON audit_log (actor_user_id, occurred_at DESC);
CREATE INDEX idx_audit_action ON audit_log (action, occurred_at DESC);
CREATE OR REPLACE FUNCTION forbid_audit_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'audit_log is append-only' USING ERRCODE = 'insufficient_privilege';
END $$;
CREATE TRIGGER trg_audit_append_only BEFORE UPDATE OR DELETE ON audit_log FOR EACH ROW EXECUTE FUNCTION forbid_audit_change();

CREATE TABLE activity_event (
  id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  entity_type    varchar(40) NOT NULL,
  entity_id      uuid NOT NULL,
  type           varchar(60) NOT NULL,
  actor_user_id  uuid REFERENCES app_user(id),
  payload        jsonb NOT NULL DEFAULT '{}'::jsonb,
  occurred_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_activity_entity ON activity_event (entity_type, entity_id, occurred_at DESC);
CREATE INDEX idx_activity_actor ON activity_event (actor_user_id, occurred_at DESC);

CREATE TABLE company_settings (
  id                        smallint PRIMARY KEY DEFAULT 1 CHECK (id = 1),
  legal_name                varchar(160) NOT NULL,
  display_name              varchar(160) NOT NULL,
  address_line1             varchar(160),
  address_line2             varchar(160),
  city                      varchar(80),
  country                   varchar(80),
  email                     citext,
  phone                     varchar(40),
  website                   varchar(120),
  founder_display_name      varchar(120) NOT NULL,
  founder_title             varchar(120) NOT NULL,
  base_currency             char(3) NOT NULL REFERENCES currency(code),
  default_tax_rate          numeric(5,2) NOT NULL DEFAULT 0 CHECK (default_tax_rate BETWEEN 0 AND 100),
  quotation_validity_days   int NOT NULL DEFAULT 7 CHECK (quotation_validity_days BETWEEN 1 AND 365),
  invoice_due_days          int NOT NULL DEFAULT 7 CHECK (invoice_due_days BETWEEN 0 AND 365),
  retainer_draft_lead_days  int NOT NULL DEFAULT 5 CHECK (retainer_draft_lead_days BETWEEN 0 AND 28),
  timezone                  varchar(40) NOT NULL DEFAULT 'Asia/Karachi',
  version                   int NOT NULL DEFAULT 0,
  updated_at                timestamptz NOT NULL DEFAULT now()
);
SELECT add_updated_at_trigger('company_settings');

CREATE TABLE bank_account (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  label           varchar(80) NOT NULL,
  account_title   varchar(160) NOT NULL,
  bank_name       varchar(160) NOT NULL,
  account_number  varchar(40) NOT NULL,
  iban            varchar(40),
  swift_code      varchar(20),
  currency        char(3) REFERENCES currency(code),
  is_default      boolean NOT NULL DEFAULT false,
  active          boolean NOT NULL DEFAULT true,
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_default_bank_per_currency ON bank_account (COALESCE(currency, '***')) WHERE is_default AND active;
SELECT add_updated_at_trigger('bank_account');

CREATE TABLE document_sequence (
  name        varchar(30) PRIMARY KEY,
  prefix      varchar(10) NOT NULL DEFAULT '',
  next_value  bigint NOT NULL CHECK (next_value > 0),
  padding     int NOT NULL DEFAULT 0 CHECK (padding BETWEEN 0 AND 10)
);

CREATE TABLE lead_source (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name        varchar(60) NOT NULL UNIQUE,
  active      boolean NOT NULL DEFAULT true,
  sort_order  int NOT NULL DEFAULT 0
);

CREATE TABLE expense_category (
  id      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name    varchar(80) NOT NULL UNIQUE,
  active  boolean NOT NULL DEFAULT true
);

CREATE TABLE uploaded_file (
  id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  storage_key        varchar(200) NOT NULL UNIQUE,
  original_filename  varchar(255) NOT NULL,
  content_type       varchar(120) NOT NULL,
  size_bytes         bigint NOT NULL CHECK (size_bytes >= 0),
  sha256             char(64) NOT NULL,
  category           varchar(30) NOT NULL CHECK (category IN ('PROJECT_FILE','DELIVERABLE','TASK_ATTACHMENT','PAYMENT_PROOF',
                       'EXPENSE_RECEIPT','CLIENT_DOCUMENT','EMPLOYEE_ATTACHMENT','LEAD_IMPORT','GENERATED_PDF','BRAND_ASSET')),
  owner_entity_type  varchar(40),
  owner_entity_id    uuid,
  uploaded_by        uuid REFERENCES app_user(id),
  created_at         timestamptz NOT NULL DEFAULT now(),
  deleted_at         timestamptz,
  deleted_by         uuid REFERENCES app_user(id)
);
CREATE INDEX idx_file_owner ON uploaded_file (owner_entity_type, owner_entity_id) WHERE deleted_at IS NULL;

CREATE TABLE email_delivery (
  id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  template_key         varchar(60) NOT NULL,
  to_address           citext NOT NULL,
  cc_addresses         text,
  subject              varchar(300) NOT NULL,
  body_html            text NOT NULL,
  body_text            text NOT NULL,
  contains_secret      boolean NOT NULL DEFAULT false,
  related_entity_type  varchar(40),
  related_entity_id    uuid,
  status               varchar(20) NOT NULL CHECK (status IN ('PENDING','SENDING','SENT','RETRY_SCHEDULED','DEAD','CAPTURED','CANCELLED')),
  attempt_count        int NOT NULL DEFAULT 0,
  max_attempts         int NOT NULL DEFAULT 5,
  next_attempt_at      timestamptz NOT NULL DEFAULT now(),
  last_error           varchar(500),
  sent_at              timestamptz,
  provider_message_id  varchar(200),
  idempotency_key      varchar(120) NOT NULL UNIQUE,
  created_at           timestamptz NOT NULL DEFAULT now(),
  updated_at           timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_email_due ON email_delivery (status, next_attempt_at);
SELECT add_updated_at_trigger('email_delivery');

CREATE TABLE email_attempt (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  delivery_id     uuid NOT NULL REFERENCES email_delivery(id) ON DELETE CASCADE,
  attempt_no      int NOT NULL,
  started_at      timestamptz NOT NULL,
  finished_at     timestamptz,
  outcome         varchar(20) NOT NULL CHECK (outcome IN ('SENT','FAILED','CAPTURED')),
  smtp_reply_code int,
  error_class     varchar(200),
  error_message   varchar(500),
  UNIQUE (delivery_id, attempt_no)
);

CREATE TABLE notification (
  id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  recipient_user_id  uuid NOT NULL REFERENCES app_user(id),
  type               varchar(60) NOT NULL,
  title              varchar(200) NOT NULL,
  body               varchar(1000),
  link_path          varchar(300),
  entity_type        varchar(40),
  entity_id          uuid,
  read_at            timestamptz,
  created_at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_notification_inbox ON notification (recipient_user_id, read_at, created_at DESC);
