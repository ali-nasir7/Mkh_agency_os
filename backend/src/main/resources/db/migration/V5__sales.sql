CREATE TABLE client (
  id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  client_code        varchar(20) NOT NULL UNIQUE,
  name               varchar(160) NOT NULL,
  company            varchar(160),
  email              citext,
  phone              varchar(40),
  country            varchar(80),
  address_line1      varchar(160),
  address_line2      varchar(160),
  city               varchar(80),
  postal_code        varchar(20),
  tax_number         varchar(60),
  tax_label          varchar(40),
  default_currency   char(3) NOT NULL REFERENCES currency(code),
  source_lead_id     uuid UNIQUE,
  growth_partner_id  uuid REFERENCES growth_partner_profile(user_id),
  status             varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','INACTIVE')),
  created_by         uuid REFERENCES app_user(id),
  version            int NOT NULL DEFAULT 0,
  created_at         timestamptz NOT NULL DEFAULT now(),
  updated_at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX idx_client_name_trgm ON client USING gin (name gin_trgm_ops);
CREATE INDEX idx_client_company_trgm ON client USING gin (company gin_trgm_ops);
CREATE INDEX idx_client_email ON client (email);
CREATE INDEX idx_client_partner ON client (growth_partner_id);
SELECT add_updated_at_trigger('client');

CREATE TABLE client_note (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  client_id   uuid NOT NULL REFERENCES client(id) ON DELETE CASCADE,
  author_id   uuid NOT NULL REFERENCES app_user(id),
  body        text NOT NULL CHECK (length(body) BETWEEN 1 AND 10000),
  created_at  timestamptz NOT NULL DEFAULT now(),
  edited_at   timestamptz
);
CREATE INDEX idx_client_note ON client_note (client_id, created_at DESC);

CREATE TABLE lead (
  id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name                  varchar(160) NOT NULL,
  company               varchar(160),
  email                 citext,
  phone                 varchar(40),
  phone_normalized      varchar(20),
  country               varchar(80),
  industry              varchar(80),
  required_service_id   uuid REFERENCES service(id),
  estimated_budget      numeric(19,2) CHECK (estimated_budget >= 0),
  budget_currency       char(3) REFERENCES currency(code),
  lead_source_id        uuid REFERENCES lead_source(id),
  assigned_employee_id  uuid REFERENCES app_user(id),
  growth_partner_id     uuid REFERENCES growth_partner_profile(user_id),
  status                varchar(20) NOT NULL DEFAULT 'NEW' CHECK (status IN ('NEW','CONTACTED','QUALIFIED','PROPOSAL_SENT','NEGOTIATION','WON','LOST')),
  priority              varchar(10) NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW','MEDIUM','HIGH','URGENT')),
  follow_up_at          timestamptz,
  lost_reason           varchar(300),
  converted_client_id   uuid REFERENCES client(id),
  converted_at          timestamptz,
  duplicate_of_lead_id  uuid REFERENCES lead(id),
  submitted_by          uuid REFERENCES app_user(id),
  created_by            uuid REFERENCES app_user(id),
  version               int NOT NULL DEFAULT 0,
  created_at            timestamptz NOT NULL DEFAULT now(),
  updated_at            timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_budget_currency CHECK (estimated_budget IS NULL OR budget_currency IS NOT NULL),
  CONSTRAINT chk_lost_reason CHECK (status <> 'LOST' OR lost_reason IS NOT NULL),
  CONSTRAINT chk_converted CHECK ((converted_client_id IS NULL) = (converted_at IS NULL))
);
CREATE INDEX idx_lead_status ON lead (status);
CREATE INDEX idx_lead_assigned ON lead (assigned_employee_id, status);
CREATE INDEX idx_lead_partner ON lead (growth_partner_id, created_at DESC);
CREATE INDEX idx_lead_follow_up ON lead (follow_up_at) WHERE status NOT IN ('WON','LOST');
CREATE INDEX idx_lead_email ON lead (email);
CREATE INDEX idx_lead_phone ON lead (phone_normalized);
CREATE INDEX idx_lead_name_trgm ON lead USING gin (name gin_trgm_ops);
CREATE INDEX idx_lead_company_trgm ON lead USING gin (company gin_trgm_ops);
SELECT add_updated_at_trigger('lead');

ALTER TABLE client ADD CONSTRAINT fk_client_source_lead FOREIGN KEY (source_lead_id) REFERENCES lead(id);

CREATE TABLE lead_note (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  lead_id     uuid NOT NULL REFERENCES lead(id) ON DELETE CASCADE,
  author_id   uuid NOT NULL REFERENCES app_user(id),
  body        text NOT NULL CHECK (length(body) BETWEEN 1 AND 10000),
  created_at  timestamptz NOT NULL DEFAULT now(),
  edited_at   timestamptz
);
CREATE INDEX idx_lead_note ON lead_note (lead_id, created_at DESC);

CREATE TABLE lead_status_history (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  lead_id      uuid NOT NULL REFERENCES lead(id) ON DELETE CASCADE,
  from_status  varchar(20),
  to_status    varchar(20) NOT NULL,
  changed_by   uuid REFERENCES app_user(id),
  changed_at   timestamptz NOT NULL DEFAULT now(),
  note         varchar(300)
);
CREATE INDEX idx_lead_status_history ON lead_status_history (lead_id, changed_at DESC);

CREATE TABLE lead_import_batch (
  id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  file_id         uuid NOT NULL REFERENCES uploaded_file(id),
  status          varchar(20) NOT NULL CHECK (status IN ('VALIDATED','COMMITTED','DISCARDED')),
  total_rows      int NOT NULL DEFAULT 0,
  imported_rows   int NOT NULL DEFAULT 0,
  duplicate_rows  int NOT NULL DEFAULT 0,
  error_rows      int NOT NULL DEFAULT 0,
  created_by      uuid NOT NULL REFERENCES app_user(id),
  created_at      timestamptz NOT NULL DEFAULT now(),
  committed_at    timestamptz
);

CREATE TABLE lead_import_row (
  id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  batch_id    uuid NOT NULL REFERENCES lead_import_batch(id) ON DELETE CASCADE,
  row_number  int NOT NULL,
  raw_data    jsonb NOT NULL,
  outcome     varchar(20) NOT NULL CHECK (outcome IN ('VALID','DUPLICATE','INVALID','IMPORTED','SKIPPED')),
  messages    jsonb NOT NULL DEFAULT '[]'::jsonb,
  lead_id     uuid REFERENCES lead(id),
  UNIQUE (batch_id, row_number)
);

CREATE TABLE quotation (
  id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  number              varchar(20) UNIQUE,
  lead_id             uuid REFERENCES lead(id),
  client_id           uuid REFERENCES client(id),
  title               varchar(200) NOT NULL,
  currency            char(3) NOT NULL REFERENCES currency(code),
  issue_date          date,
  valid_until         date,
  status              varchar(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','SENT','ACCEPTED','REJECTED','EXPIRED','CANCELLED','CONVERTED')),
  discount_type       varchar(10) CHECK (discount_type IN ('AMOUNT','PERCENT')),
  discount_value      numeric(19,2) CHECK (discount_value >= 0),
  subtotal_one_time   numeric(19,2) NOT NULL DEFAULT 0,
  subtotal_monthly    numeric(19,2) NOT NULL DEFAULT 0,
  discount_total      numeric(19,2) NOT NULL DEFAULT 0,
  tax_total_one_time  numeric(19,2) NOT NULL DEFAULT 0,
  tax_total_monthly   numeric(19,2) NOT NULL DEFAULT 0,
  total_one_time      numeric(19,2) NOT NULL DEFAULT 0,
  total_monthly       numeric(19,2) NOT NULL DEFAULT 0,
  notes               text,
  terms               text,
  pdf_file_id         uuid REFERENCES uploaded_file(id),
  sent_at             timestamptz,
  accepted_at         timestamptz,
  rejected_at         timestamptz,
  rejection_reason    varchar(300),
  converted_at        timestamptz,
  converted_by        uuid REFERENCES app_user(id),
  created_by          uuid REFERENCES app_user(id),
  version             int NOT NULL DEFAULT 0,
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_quotation_party CHECK (lead_id IS NOT NULL OR client_id IS NOT NULL),
  CONSTRAINT chk_quotation_number CHECK (status = 'DRAFT' OR number IS NOT NULL),
  CONSTRAINT chk_quotation_dates CHECK (valid_until IS NULL OR issue_date IS NULL OR valid_until >= issue_date),
  CONSTRAINT chk_quotation_totals CHECK (total_one_time >= 0 AND total_monthly >= 0)
);
CREATE INDEX idx_quotation_status ON quotation (status, valid_until);
CREATE INDEX idx_quotation_client ON quotation (client_id);
CREATE INDEX idx_quotation_lead ON quotation (lead_id);
SELECT add_updated_at_trigger('quotation');

CREATE TABLE quotation_item (
  id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  quotation_id         uuid NOT NULL REFERENCES quotation(id) ON DELETE CASCADE,
  line_no              int NOT NULL CHECK (line_no > 0),
  service_id           uuid REFERENCES service(id),
  package_id           uuid REFERENCES service_package(id),
  description          varchar(300) NOT NULL,
  billing_type         varchar(10) NOT NULL CHECK (billing_type IN ('ONE_TIME','MONTHLY')),
  quantity             numeric(12,2) NOT NULL CHECK (quantity > 0),
  unit_price           numeric(19,2) NOT NULL CHECK (unit_price >= 0),
  discount_amount      numeric(19,2) NOT NULL DEFAULT 0 CHECK (discount_amount >= 0),
  tax_rate             numeric(5,2) NOT NULL DEFAULT 0 CHECK (tax_rate BETWEEN 0 AND 100),
  line_subtotal        numeric(19,2) NOT NULL,
  line_tax             numeric(19,2) NOT NULL,
  line_total           numeric(19,2) NOT NULL CHECK (line_total >= 0),
  retainer_start_date  date,
  UNIQUE (quotation_id, line_no)
);
