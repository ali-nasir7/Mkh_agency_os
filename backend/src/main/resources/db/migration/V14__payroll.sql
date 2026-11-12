-- Payroll V1 (release 2026-11; supersedes C-08 "no payroll in V1" for payslips only).
--
-- The Founder enters each month's figures per employee on the lines of the approved payslip template
-- (documents/layouts/payslip.json, from payslip-sample.pdf). The system only adds them up: no tax or
-- salary rules are computed. CNIC and IBAN are never stored (C-08 still applies to them).
--
-- Lifecycle: DRAFT -> ISSUED (PDF rendered and stored, employee can see it). A mistake in an issued payslip
-- is fixed by a correction: a new DRAFT that supersedes it; issuing the correction marks the original
-- SUPERSEDED. Issued figures are never edited in place.

INSERT INTO permission (code, permission_group, description, founder_only) VALUES
  ('PAYROLL_MANAGE', 'F', 'Payroll: create, issue and correct payslips for every employee', true),
  ('PAYSLIP_VIEW_OWN', 'S', 'Own issued payslips', false);
INSERT INTO profile_permission (profile_key, permission_code) VALUES
  ('FOUNDER', 'PAYROLL_MANAGE'),
  ('FOUNDER', 'PAYSLIP_VIEW_OWN'),
  ('EMPLOYEE_EXECUTIVE', 'PAYSLIP_VIEW_OWN'),
  ('EMPLOYEE_STANDARD', 'PAYSLIP_VIEW_OWN');

CREATE TABLE payslip (
  id                 uuid PRIMARY KEY,
  employee_user_id   uuid NOT NULL REFERENCES app_user(id),
  period_month       date NOT NULL CHECK (extract(day FROM period_month) = 1),
  pay_date           date NOT NULL,
  status             varchar(12) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','ISSUED','SUPERSEDED')),
  supersedes_id      uuid REFERENCES payslip(id),
  correction_reason  varchar(500),

  -- employee details as printed (snapshot, so later profile edits never rewrite an issued payslip)
  employee_name      varchar(120) NOT NULL,
  employee_code      varchar(20) NOT NULL,
  designation        varchar(80) NOT NULL,
  department         varchar(80),
  employment_type    varchar(20) NOT NULL,
  joining_date       date,
  bank_name          varchar(80),
  payment_mode       varchar(40) NOT NULL DEFAULT 'Bank Transfer',

  total_days         int NOT NULL CHECK (total_days BETWEEN 1 AND 31),
  absent_days        int NOT NULL DEFAULT 0 CHECK (absent_days >= 0),
  paid_days          int GENERATED ALWAYS AS (total_days - absent_days) STORED,

  basic_salary       numeric(14,2) NOT NULL DEFAULT 0 CHECK (basic_salary >= 0),
  house_rent         numeric(14,2) NOT NULL DEFAULT 0 CHECK (house_rent >= 0),
  conveyance         numeric(14,2) NOT NULL DEFAULT 0 CHECK (conveyance >= 0),
  medical            numeric(14,2) NOT NULL DEFAULT 0 CHECK (medical >= 0),
  overtime           numeric(14,2) NOT NULL DEFAULT 0 CHECK (overtime >= 0),
  income_tax         numeric(14,2) NOT NULL DEFAULT 0 CHECK (income_tax >= 0),
  eobi               numeric(14,2) NOT NULL DEFAULT 0 CHECK (eobi >= 0),
  advance_recovery   numeric(14,2) NOT NULL DEFAULT 0 CHECK (advance_recovery >= 0),
  absent_deduction   numeric(14,2) NOT NULL DEFAULT 0 CHECK (absent_deduction >= 0),
  other_deductions   numeric(14,2) NOT NULL DEFAULT 0 CHECK (other_deductions >= 0),
  gross_earnings     numeric(14,2) NOT NULL,
  total_deductions   numeric(14,2) NOT NULL,
  net_pay            numeric(14,2) NOT NULL,

  prepared_by_name   varchar(120),
  prepared_by_title  varchar(120),
  signatory_name     varchar(120),
  signatory_title    varchar(120),

  pdf_file_id        uuid REFERENCES uploaded_file(id),
  created_by         uuid REFERENCES app_user(id),
  issued_by          uuid REFERENCES app_user(id),
  issued_at          timestamptz,
  version            int NOT NULL DEFAULT 0,
  created_at         timestamptz NOT NULL DEFAULT now(),
  updated_at         timestamptz NOT NULL DEFAULT now(),

  CONSTRAINT chk_payslip_absent_le_total CHECK (absent_days <= total_days),
  CONSTRAINT chk_payslip_gross CHECK (gross_earnings = basic_salary + house_rent + conveyance + medical + overtime),
  CONSTRAINT chk_payslip_deductions CHECK (total_deductions = income_tax + eobi + advance_recovery + absent_deduction + other_deductions),
  CONSTRAINT chk_payslip_net CHECK (net_pay = gross_earnings - total_deductions AND net_pay >= 0),
  CONSTRAINT chk_payslip_issued CHECK (status = 'DRAFT' OR (pdf_file_id IS NOT NULL AND issued_at IS NOT NULL AND issued_by IS NOT NULL)),
  CONSTRAINT chk_payslip_correction CHECK ((supersedes_id IS NULL) = (correction_reason IS NULL))
);
-- one issued payslip and at most one open draft (new or correction) per employee and month
CREATE UNIQUE INDEX uq_payslip_issued ON payslip (employee_user_id, period_month) WHERE status = 'ISSUED';
CREATE UNIQUE INDEX uq_payslip_draft ON payslip (employee_user_id, period_month) WHERE status = 'DRAFT';
CREATE UNIQUE INDEX uq_payslip_supersedes ON payslip (supersedes_id) WHERE supersedes_id IS NOT NULL;
CREATE INDEX idx_payslip_employee ON payslip (employee_user_id, period_month DESC);
CREATE INDEX idx_payslip_period ON payslip (period_month DESC, status);
SELECT add_updated_at_trigger('payslip');

-- Issued figures are frozen: after ISSUED only the move to SUPERSEDED is allowed; SUPERSEDED is final.
CREATE FUNCTION forbid_issued_payslip_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'DELETE' THEN
    IF OLD.status <> 'DRAFT' THEN RAISE EXCEPTION 'Issued payslips cannot be deleted'; END IF;
    RETURN OLD;
  END IF;
  IF OLD.status = 'SUPERSEDED' THEN RAISE EXCEPTION 'A superseded payslip cannot change'; END IF;
  IF OLD.status = 'ISSUED' THEN
    IF NEW.status <> 'SUPERSEDED' OR
       (NEW.employee_user_id, NEW.period_month, NEW.pay_date, NEW.net_pay, NEW.gross_earnings, NEW.total_deductions, NEW.pdf_file_id)
         IS DISTINCT FROM (OLD.employee_user_id, OLD.period_month, OLD.pay_date, OLD.net_pay, OLD.gross_earnings, OLD.total_deductions, OLD.pdf_file_id)
    THEN RAISE EXCEPTION 'Issued payslips cannot be edited; issue a correction instead'; END IF;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER trg_payslip_frozen BEFORE UPDATE OR DELETE ON payslip FOR EACH ROW EXECUTE FUNCTION forbid_issued_payslip_change();
