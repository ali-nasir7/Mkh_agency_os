CREATE TABLE expense (
  id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  category_id           uuid NOT NULL REFERENCES expense_category(id),
  expense_date          date NOT NULL,
  amount                numeric(19,2) NOT NULL CHECK (amount > 0),
  currency              char(3) NOT NULL REFERENCES currency(code),
  exchange_rate_to_pkr  numeric(19,8) NOT NULL CHECK (exchange_rate_to_pkr > 0),
  amount_pkr            numeric(19,2) NOT NULL CHECK (amount_pkr > 0),
  payment_method        varchar(20) NOT NULL CHECK (payment_method IN ('BANK_TRANSFER','CASH','CHEQUE','CARD','ONLINE_TRANSFER','OTHER')),
  vendor                varchar(160),
  description           varchar(1000) NOT NULL,
  receipt_file_id       uuid REFERENCES uploaded_file(id),
  status                varchar(10) NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN ('SUBMITTED','APPROVED','REJECTED')),
  created_by            uuid NOT NULL REFERENCES app_user(id),
  approved_by           uuid REFERENCES app_user(id),
  approved_at           timestamptz,
  rejection_reason      varchar(300),
  version               int NOT NULL DEFAULT 0,
  created_at            timestamptz NOT NULL DEFAULT now(),
  updated_at            timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_expense_pkr_rate CHECK (currency <> 'PKR' OR exchange_rate_to_pkr = 1),
  CONSTRAINT chk_expense_decision CHECK ((status = 'SUBMITTED') = (approved_at IS NULL)),
  CONSTRAINT chk_expense_rejected CHECK (status <> 'REJECTED' OR rejection_reason IS NOT NULL)
);
CREATE INDEX idx_expense_date ON expense (expense_date) WHERE status = 'APPROVED';
CREATE INDEX idx_expense_status ON expense (status);
SELECT add_updated_at_trigger('expense');

CREATE TABLE commission_rule (
  id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  name                 varchar(120) NOT NULL UNIQUE,
  basis                varchar(30) NOT NULL CHECK (basis IN ('PERCENT_OF_COLLECTED','FLAT_PER_CONVERSION')),
  rate_percent         numeric(5,2) CHECK (rate_percent > 0 AND rate_percent <= 100),
  flat_amount          numeric(19,2) CHECK (flat_amount > 0),
  flat_currency        char(3) REFERENCES currency(code),
  applies_to           varchar(10) NOT NULL CHECK (applies_to IN ('ONE_TIME','RETAINER','ALL')),
  max_retainer_months  int CHECK (max_retainer_months > 0),
  active               boolean NOT NULL DEFAULT true,
  created_by           uuid REFERENCES app_user(id),
  created_at           timestamptz NOT NULL DEFAULT now(),
  updated_at           timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_rule_basis CHECK (
    (basis = 'PERCENT_OF_COLLECTED' AND rate_percent IS NOT NULL AND flat_amount IS NULL) OR
    (basis = 'FLAT_PER_CONVERSION' AND flat_amount IS NOT NULL AND flat_currency IS NOT NULL AND rate_percent IS NULL))
);
SELECT add_updated_at_trigger('commission_rule');

CREATE EXTENSION IF NOT EXISTS btree_gist;
CREATE TABLE growth_partner_rule_assignment (
  id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  growth_partner_id  uuid NOT NULL REFERENCES growth_partner_profile(user_id),
  rule_id            uuid NOT NULL REFERENCES commission_rule(id),
  effective_from     date NOT NULL,
  effective_to       date,
  CONSTRAINT chk_assignment_period CHECK (effective_to IS NULL OR effective_to >= effective_from),
  CONSTRAINT ex_assignment_overlap EXCLUDE USING gist (
    growth_partner_id WITH =, daterange(effective_from, COALESCE(effective_to, 'infinity'::date), '[]') WITH &&)
);

CREATE TABLE commission (
  id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  growth_partner_id     uuid NOT NULL REFERENCES growth_partner_profile(user_id),
  client_id             uuid NOT NULL REFERENCES client(id),
  lead_id               uuid REFERENCES lead(id),
  invoice_id            uuid REFERENCES invoice(id),
  payment_id            uuid REFERENCES payment(id),
  rule_id               uuid NOT NULL REFERENCES commission_rule(id),
  rule_snapshot         jsonb NOT NULL,
  base_amount           numeric(19,2) NOT NULL CHECK (base_amount >= 0),
  currency              char(3) NOT NULL REFERENCES currency(code),
  exchange_rate_to_pkr  numeric(19,8) NOT NULL CHECK (exchange_rate_to_pkr > 0),
  amount                numeric(19,2) NOT NULL CHECK (amount >= 0),
  amount_pkr            numeric(19,2) NOT NULL CHECK (amount_pkr >= 0),
  status                varchar(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','ELIGIBLE','APPROVED','PAID','REJECTED','VOID')),
  eligible_at           timestamptz,
  approved_by           uuid REFERENCES app_user(id),
  approved_at           timestamptz,
  paid_at               timestamptz,
  paid_reference        varchar(120),
  rejection_reason      varchar(300),
  version               int NOT NULL DEFAULT 0,
  created_at            timestamptz NOT NULL DEFAULT now(),
  updated_at            timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT uq_commission_payment_rule UNIQUE (payment_id, rule_id),
  CONSTRAINT chk_commission_paid CHECK (status <> 'PAID' OR (approved_at IS NOT NULL AND paid_at IS NOT NULL AND eligible_at IS NOT NULL)),
  CONSTRAINT chk_commission_approved CHECK (status NOT IN ('APPROVED','PAID') OR (approved_at IS NOT NULL AND eligible_at IS NOT NULL)),
  CONSTRAINT chk_commission_eligible CHECK (status IN ('PENDING','REJECTED','VOID') OR payment_id IS NOT NULL OR rule_snapshot->>'basis' = 'FLAT_PER_CONVERSION')
);
CREATE INDEX idx_commission_partner ON commission (growth_partner_id, status);
SELECT add_updated_at_trigger('commission');
