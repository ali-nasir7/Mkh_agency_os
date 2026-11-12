CREATE TABLE retainer (
  id                        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  retainer_code             varchar(20) NOT NULL UNIQUE,
  client_id                 uuid NOT NULL REFERENCES client(id),
  service_id                uuid REFERENCES service(id),
  package_id                uuid REFERENCES service_package(id),
  source_quotation_id       uuid REFERENCES quotation(id),
  source_quotation_item_id  uuid UNIQUE REFERENCES quotation_item(id),
  title                     varchar(200) NOT NULL,
  currency                  char(3) NOT NULL REFERENCES currency(code),
  monthly_amount            numeric(19,2) NOT NULL CHECK (monthly_amount > 0),
  tax_rate                  numeric(5,2) NOT NULL DEFAULT 0 CHECK (tax_rate BETWEEN 0 AND 100),
  billing_cycle             varchar(10) NOT NULL DEFAULT 'MONTHLY' CHECK (billing_cycle IN ('MONTHLY')),
  billing_day               smallint NOT NULL CHECK (billing_day BETWEEN 1 AND 28),
  start_date                date NOT NULL,
  next_billing_date         date,
  renewal_date              date,
  status                    varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','PAUSED','CANCELLED','ENDED')),
  paused_at                 timestamptz,
  cancelled_at              timestamptz,
  cancel_reason             varchar(300),
  created_by                uuid REFERENCES app_user(id),
  version                   int NOT NULL DEFAULT 0,
  created_at                timestamptz NOT NULL DEFAULT now(),
  updated_at                timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_retainer_renewal CHECK (renewal_date IS NULL OR renewal_date >= start_date)
);
CREATE INDEX idx_retainer_due ON retainer (status, next_billing_date);
CREATE INDEX idx_retainer_client ON retainer (client_id);
SELECT add_updated_at_trigger('retainer');

CREATE TABLE invoice (
  id                            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  number                        varchar(20) UNIQUE,
  client_id                     uuid NOT NULL REFERENCES client(id),
  invoice_type                  varchar(10) NOT NULL CHECK (invoice_type IN ('ONE_TIME','RETAINER','MANUAL')),
  source_quotation_id           uuid REFERENCES quotation(id),
  retainer_id                   uuid REFERENCES retainer(id),
  period_start                  date,
  period_end                    date,
  project_id                    uuid REFERENCES project(id),
  currency                      char(3) NOT NULL REFERENCES currency(code),
  exchange_rate_to_pkr_at_issue numeric(19,8) CHECK (exchange_rate_to_pkr_at_issue > 0),
  issue_date                    date,
  due_date                      date,
  status                        varchar(20) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','ISSUED','PARTIALLY_PAID','PAID','OVERDUE','CANCELLED')),
  discount_type                 varchar(10) CHECK (discount_type IN ('AMOUNT','PERCENT')),
  discount_value                numeric(19,2) CHECK (discount_value >= 0),
  subtotal                      numeric(19,2) NOT NULL DEFAULT 0 CHECK (subtotal >= 0),
  discount_total                numeric(19,2) NOT NULL DEFAULT 0 CHECK (discount_total >= 0),
  tax_total                     numeric(19,2) NOT NULL DEFAULT 0 CHECK (tax_total >= 0),
  total                         numeric(19,2) NOT NULL DEFAULT 0 CHECK (total >= 0),
  amount_paid                   numeric(19,2) NOT NULL DEFAULT 0 CHECK (amount_paid >= 0),
  amount_credited               numeric(19,2) NOT NULL DEFAULT 0 CHECK (amount_credited >= 0),
  balance_due                   numeric(19,2) NOT NULL DEFAULT 0,
  notes                         text,
  payment_instructions          text,
  bank_account_id               uuid REFERENCES bank_account(id),
  pdf_file_id                   uuid REFERENCES uploaded_file(id),
  issued_at                     timestamptz,
  issued_by                     uuid REFERENCES app_user(id),
  cancelled_at                  timestamptz,
  cancelled_by                  uuid REFERENCES app_user(id),
  cancel_reason                 varchar(300),
  created_by                    uuid REFERENCES app_user(id),
  version                       int NOT NULL DEFAULT 0,
  created_at                    timestamptz NOT NULL DEFAULT now(),
  updated_at                    timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT chk_invoice_balance CHECK (balance_due = total - amount_paid - amount_credited AND balance_due >= 0),
  CONSTRAINT chk_invoice_issued CHECK (status IN ('DRAFT') OR (number IS NOT NULL AND issue_date IS NOT NULL AND due_date IS NOT NULL AND issued_at IS NOT NULL)),
  CONSTRAINT chk_invoice_rate CHECK (status = 'DRAFT' OR currency = 'PKR' OR exchange_rate_to_pkr_at_issue IS NOT NULL),
  CONSTRAINT chk_invoice_due CHECK (due_date IS NULL OR issue_date IS NULL OR due_date >= issue_date),
  CONSTRAINT chk_invoice_retainer CHECK ((invoice_type = 'RETAINER') = (retainer_id IS NOT NULL)),
  CONSTRAINT chk_invoice_cancelled CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL)),
  CONSTRAINT uq_invoice_retainer_period UNIQUE (retainer_id, period_start)
);
CREATE INDEX idx_invoice_status_due ON invoice (status, due_date);
CREATE INDEX idx_invoice_client ON invoice (client_id, issue_date DESC);
CREATE INDEX idx_invoice_issue_date ON invoice (issue_date) WHERE status NOT IN ('DRAFT','CANCELLED');
CREATE INDEX idx_invoice_number_trgm ON invoice USING gin (number gin_trgm_ops);
SELECT add_updated_at_trigger('invoice');

CREATE TABLE invoice_item (
  id                        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  invoice_id                uuid NOT NULL REFERENCES invoice(id) ON DELETE CASCADE,
  line_no                   int NOT NULL CHECK (line_no > 0),
  service_id                uuid REFERENCES service(id),
  description               varchar(300) NOT NULL,
  quantity                  numeric(12,2) NOT NULL CHECK (quantity > 0),
  unit_price                numeric(19,2) NOT NULL CHECK (unit_price >= 0),
  discount_amount           numeric(19,2) NOT NULL DEFAULT 0 CHECK (discount_amount >= 0),
  tax_rate                  numeric(5,2) NOT NULL DEFAULT 0 CHECK (tax_rate BETWEEN 0 AND 100),
  line_subtotal             numeric(19,2) NOT NULL,
  line_tax                  numeric(19,2) NOT NULL CHECK (line_tax >= 0),
  line_total                numeric(19,2) NOT NULL CHECK (line_total >= 0),
  source_quotation_item_id  uuid REFERENCES quotation_item(id),
  UNIQUE (invoice_id, line_no)
);

-- Issued invoices are frozen: their lines cannot change.
CREATE OR REPLACE FUNCTION forbid_issued_invoice_item_change() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE st varchar;
BEGIN
  SELECT status INTO st FROM invoice WHERE id = COALESCE(NEW.invoice_id, OLD.invoice_id);
  IF st IS NOT NULL AND st <> 'DRAFT' THEN
    RAISE EXCEPTION 'Lines of an issued invoice cannot change' USING ERRCODE = 'check_violation';
  END IF;
  RETURN COALESCE(NEW, OLD);
END $$;
CREATE TRIGGER trg_invoice_item_frozen BEFORE INSERT OR UPDATE OR DELETE ON invoice_item
  FOR EACH ROW EXECUTE FUNCTION forbid_issued_invoice_item_change();

CREATE TABLE payment (
  id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  invoice_id            uuid NOT NULL REFERENCES invoice(id),
  amount                numeric(19,2) NOT NULL CHECK (amount > 0),
  currency              char(3) NOT NULL REFERENCES currency(code),
  exchange_rate_to_pkr  numeric(19,8) NOT NULL CHECK (exchange_rate_to_pkr > 0),
  amount_pkr            numeric(19,2) NOT NULL CHECK (amount_pkr > 0),
  payment_date          date NOT NULL,
  method                varchar(20) NOT NULL CHECK (method IN ('BANK_TRANSFER','CASH','CHEQUE','ONLINE_TRANSFER','OTHER')),
  reference             varchar(120),
  proof_file_id         uuid REFERENCES uploaded_file(id),
  notes                 varchar(1000),
  recorded_by           uuid NOT NULL REFERENCES app_user(id),
  recorded_at           timestamptz NOT NULL DEFAULT now(),
  voided_at             timestamptz,
  voided_by             uuid REFERENCES app_user(id),
  void_reason           varchar(300),
  CONSTRAINT chk_payment_pkr_rate CHECK (currency <> 'PKR' OR exchange_rate_to_pkr = 1),
  CONSTRAINT chk_payment_void CHECK ((voided_at IS NULL) = (void_reason IS NULL))
);
CREATE INDEX idx_payment_invoice ON payment (invoice_id) WHERE voided_at IS NULL;
CREATE INDEX idx_payment_date ON payment (payment_date) WHERE voided_at IS NULL;

CREATE OR REPLACE FUNCTION check_payment_currency() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.currency <> (SELECT currency FROM invoice WHERE id = NEW.invoice_id) THEN
    RAISE EXCEPTION 'Payment currency must equal invoice currency' USING ERRCODE = 'check_violation';
  END IF;
  IF TG_OP = 'UPDATE' AND (NEW.amount, NEW.currency, NEW.exchange_rate_to_pkr, NEW.amount_pkr, NEW.invoice_id, NEW.payment_date)
       IS DISTINCT FROM (OLD.amount, OLD.currency, OLD.exchange_rate_to_pkr, OLD.amount_pkr, OLD.invoice_id, OLD.payment_date) THEN
    RAISE EXCEPTION 'Recorded payments are immutable; void and re-record instead' USING ERRCODE = 'check_violation';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER trg_payment_currency BEFORE INSERT OR UPDATE ON payment FOR EACH ROW EXECUTE FUNCTION check_payment_currency();
CREATE OR REPLACE FUNCTION forbid_delete() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION '% rows cannot be deleted', TG_TABLE_NAME USING ERRCODE = 'insufficient_privilege';
END $$;
CREATE TRIGGER trg_payment_no_delete BEFORE DELETE ON payment FOR EACH ROW EXECUTE FUNCTION forbid_delete();

CREATE TABLE credit_note (
  id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  number                varchar(20) NOT NULL UNIQUE,
  invoice_id            uuid NOT NULL REFERENCES invoice(id),
  amount                numeric(19,2) NOT NULL CHECK (amount > 0),
  currency              char(3) NOT NULL REFERENCES currency(code),
  exchange_rate_to_pkr  numeric(19,8) NOT NULL CHECK (exchange_rate_to_pkr > 0),
  reason                varchar(500) NOT NULL,
  issued_at             timestamptz NOT NULL DEFAULT now(),
  issued_by             uuid NOT NULL REFERENCES app_user(id),
  pdf_file_id           uuid REFERENCES uploaded_file(id)
);
CREATE TRIGGER trg_credit_note_no_delete BEFORE DELETE ON credit_note FOR EACH ROW EXECUTE FUNCTION forbid_delete();

CREATE TABLE invoice_status_history (
  id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  invoice_id   uuid NOT NULL REFERENCES invoice(id),
  from_status  varchar(20),
  to_status    varchar(20) NOT NULL,
  changed_by   uuid REFERENCES app_user(id),
  changed_at   timestamptz NOT NULL DEFAULT now(),
  reason       varchar(300)
);
CREATE INDEX idx_invoice_status_history ON invoice_status_history (invoice_id, changed_at);
