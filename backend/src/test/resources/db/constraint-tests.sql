-- Database-level business rule tests. Run inside a transaction on a migrated database; rolled back at the end.
\set ON_ERROR_STOP 1
BEGIN;
CREATE FUNCTION pg_temp.expect_error(sql text, label text) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  BEGIN
    EXECUTE sql;
  EXCEPTION
    WHEN foreign_key_violation THEN RAISE EXCEPTION 'FAIL: % refused for the wrong reason (foreign key): %', label, SQLERRM;
    WHEN OTHERS THEN
    RAISE NOTICE 'PASS (refused): % [%]', label, SQLSTATE;
    RETURN;
  END;
  RAISE EXCEPTION 'FAIL: % was accepted', label;
END $$;

INSERT INTO app_user (id, email, password_hash, full_name, role, status, email_verified_at)
  VALUES ('00000000-0000-0000-0000-000000000001','founder@test.local','x','Founder','FOUNDER','ACTIVE',now());
INSERT INTO app_user (id, email, password_hash, full_name, role, access_level, status, email_verified_at)
  VALUES ('00000000-0000-0000-0000-000000000002','ali@test.local','x','Ali','EMPLOYEE','EXECUTIVE','ACTIVE',now());
INSERT INTO app_user (id, email, password_hash, full_name, role, status, email_verified_at)
  VALUES ('00000000-0000-0000-0000-000000000003','gp@test.local','x','Partner','GROWTH_PARTNER','ACTIVE',now());

SELECT pg_temp.expect_error($$INSERT INTO app_user (email,password_hash,full_name,role,status,email_verified_at) VALUES ('f2@t.l','x','F2','FOUNDER','ACTIVE',now())$$, 'second founder');
SELECT pg_temp.expect_error($$INSERT INTO app_user (email,password_hash,full_name,role,status) VALUES ('e@t.l','x','E','EMPLOYEE','ACTIVE')$$, 'employee without access level');
SELECT pg_temp.expect_error($$INSERT INTO app_user (email,password_hash,full_name,role,access_level,status) VALUES ('e2@t.l','x','E','EMPLOYEE','STANDARD','ACTIVE')$$, 'active without verified email');
SELECT pg_temp.expect_error($$INSERT INTO app_user (email,password_hash,full_name,role,access_level,status,email_verified_at) VALUES ('g2@t.l','x','G','GROWTH_PARTNER','EXECUTIVE','ACTIVE',now())$$, 'access level on growth partner');
SELECT pg_temp.expect_error($$INSERT INTO user_permission_grant VALUES ('00000000-0000-0000-0000-000000000002','BANK_ACCOUNT_MANAGE','00000000-0000-0000-0000-000000000001',now())$$, 'grant founder-only permission');
SELECT pg_temp.expect_error($$INSERT INTO user_permission_grant VALUES ('00000000-0000-0000-0000-000000000003','LEAD_MANAGE_ALL','00000000-0000-0000-0000-000000000001',now())$$, 'grant to growth partner');
INSERT INTO user_permission_grant VALUES ('00000000-0000-0000-0000-000000000002','LEAD_MANAGE_ALL','00000000-0000-0000-0000-000000000001',now());

INSERT INTO audit_log (action) VALUES ('TEST');
SELECT pg_temp.expect_error($$UPDATE audit_log SET action='X'$$, 'audit update');
SELECT pg_temp.expect_error($$DELETE FROM audit_log$$, 'audit delete');

-- Profile sanity: executive has no founder-only permission, founder has all F+E+S
DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM profile_permission pp JOIN permission p ON p.code = pp.permission_code
             WHERE pp.profile_key <> 'FOUNDER' AND p.founder_only) THEN RAISE EXCEPTION 'FAIL: founder-only permission on another profile'; END IF;
  IF (SELECT count(*) FROM profile_permission WHERE profile_key='FOUNDER') <> (SELECT count(*) FROM permission WHERE permission_group IN ('F','E','S'))
    THEN RAISE EXCEPTION 'FAIL: founder profile incomplete'; END IF;
  RAISE NOTICE 'PASS: profile mapping';
END $$;

-- C-34: Founder-only is exactly ownership + critical security; Executive holds 80-90% of the Founder's permissions
DO $$ DECLARE f int; e int; reserved text;
BEGIN
  SELECT string_agg(code, ',' ORDER BY code) INTO reserved FROM permission WHERE founder_only;
  IF reserved <> 'ACCESS_MANAGE,BANK_ACCOUNT_MANAGE,EXPENSE_APPROVE,OWNERSHIP_MANAGE,SECURITY_CONFIG_MANAGE,SESSION_MANAGE_ALL'
    THEN RAISE EXCEPTION 'FAIL: unexpected Founder-only set %', reserved; END IF;
  SELECT count(*) INTO f FROM profile_permission WHERE profile_key = 'FOUNDER';
  SELECT count(*) INTO e FROM profile_permission WHERE profile_key = 'EMPLOYEE_EXECUTIVE';
  IF e * 100 < f * 80 OR e * 100 > f * 90 THEN RAISE EXCEPTION 'FAIL: executive holds % of % founder permissions', e, f; END IF;
  IF NOT EXISTS (SELECT 1 FROM profile_permission WHERE profile_key = 'EMPLOYEE_EXECUTIVE' AND permission_code = 'INVOICE_MANAGE')
     OR NOT EXISTS (SELECT 1 FROM profile_permission WHERE profile_key = 'EMPLOYEE_EXECUTIVE' AND permission_code = 'PAYMENT_MANAGE')
     OR NOT EXISTS (SELECT 1 FROM profile_permission WHERE profile_key = 'EMPLOYEE_EXECUTIVE' AND permission_code = 'EMPLOYEE_ACCOUNT_MANAGE')
     OR NOT EXISTS (SELECT 1 FROM profile_permission WHERE profile_key = 'EMPLOYEE_EXECUTIVE' AND permission_code = 'GROWTH_PARTNER_MANAGE')
    THEN RAISE EXCEPTION 'FAIL: executive lacks financial/people operations'; END IF;
  RAISE NOTICE 'PASS: executive holds % of % founder permissions (% %%)', e, f, round(e * 100.0 / f);
END $$;

-- C-33: Growth Partner = client portal only; no referral model left
DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM profile_permission WHERE profile_key = 'GROWTH_PARTNER' AND permission_code NOT LIKE 'PORTAL\_%' AND permission_code <> 'SELF_SERVICE')
    THEN RAISE EXCEPTION 'FAIL: growth partner holds a non-portal permission'; END IF;
  IF to_regclass('commission') IS NOT NULL OR to_regclass('commission_rule') IS NOT NULL
     OR EXISTS (SELECT 1 FROM information_schema.columns WHERE column_name = 'growth_partner_id' AND table_name IN ('lead','client'))
    THEN RAISE EXCEPTION 'FAIL: referral/commission model still present'; END IF;
  RAISE NOTICE 'PASS: growth partner is a client portal account';
END $$;

INSERT INTO client (id, client_code, name, default_currency)
  VALUES ('00000000-0000-0000-0000-0000000000c1','CL-0001','Client','USD');
SELECT pg_temp.expect_error($$INSERT INTO growth_partner_profile (user_id, partner_code) VALUES ('00000000-0000-0000-0000-000000000003','GP-001')$$, 'growth partner without a client');
INSERT INTO growth_partner_profile (user_id, partner_code, client_id) VALUES ('00000000-0000-0000-0000-000000000003','GP-001','00000000-0000-0000-0000-0000000000c1');
SELECT pg_temp.expect_error($$INSERT INTO project_comment (project_id, author_id, body, visibility) VALUES (gen_random_uuid(), '00000000-0000-0000-0000-000000000001', 'x', 'PUBLIC')$$, 'unknown comment visibility');
INSERT INTO invoice (id, client_id, invoice_type, currency, subtotal, total, balance_due)
  VALUES ('00000000-0000-0000-0000-0000000000a1','00000000-0000-0000-0000-0000000000c1','ONE_TIME','USD',100,100,100);
SELECT pg_temp.expect_error($$UPDATE invoice SET balance_due = 90 WHERE id='00000000-0000-0000-0000-0000000000a1'$$, 'balance not equal to total - paid - credited');
SELECT pg_temp.expect_error($$UPDATE invoice SET status='ISSUED' WHERE id='00000000-0000-0000-0000-0000000000a1'$$, 'issue without number/dates/rate');
INSERT INTO invoice_item (invoice_id, line_no, description, quantity, unit_price, line_subtotal, line_tax, line_total)
  VALUES ('00000000-0000-0000-0000-0000000000a1',1,'Website',1,100,100,0,100);
UPDATE invoice SET status='ISSUED', number='211', issue_date=current_date, due_date=current_date+7, issued_at=now(), exchange_rate_to_pkr_at_issue=280
  WHERE id='00000000-0000-0000-0000-0000000000a1';
SELECT pg_temp.expect_error($$UPDATE invoice_item SET unit_price = 1 WHERE invoice_id='00000000-0000-0000-0000-0000000000a1'$$, 'edit line of issued invoice');
SELECT pg_temp.expect_error($$INSERT INTO payment (invoice_id,amount,currency,exchange_rate_to_pkr,amount_pkr,payment_date,method,recorded_by) VALUES ('00000000-0000-0000-0000-0000000000a1',10,'PKR',1,10,current_date,'CASH','00000000-0000-0000-0000-000000000001')$$, 'payment in other currency');
INSERT INTO payment (id, invoice_id,amount,currency,exchange_rate_to_pkr,amount_pkr,payment_date,method,recorded_by)
  VALUES ('00000000-0000-0000-0000-0000000000b1','00000000-0000-0000-0000-0000000000a1',40,'USD',281,11240,current_date,'BANK_TRANSFER','00000000-0000-0000-0000-000000000001');
SELECT pg_temp.expect_error($$UPDATE payment SET amount = 50 WHERE id='00000000-0000-0000-0000-0000000000b1'$$, 'edit recorded payment');
SELECT pg_temp.expect_error($$DELETE FROM payment WHERE id='00000000-0000-0000-0000-0000000000b1'$$, 'delete payment');
UPDATE payment SET voided_at = now(), voided_by='00000000-0000-0000-0000-000000000001', void_reason='duplicate' WHERE id='00000000-0000-0000-0000-0000000000b1';


INSERT INTO retainer (id, retainer_code, client_id, title, currency, monthly_amount, billing_day, start_date)
  VALUES ('00000000-0000-0000-0000-0000000000e1','RET-0001','00000000-0000-0000-0000-0000000000c1','Meta ads','USD',500,1,'2026-11-01');
INSERT INTO invoice (client_id, invoice_type, retainer_id, period_start, currency) VALUES ('00000000-0000-0000-0000-0000000000c1','RETAINER','00000000-0000-0000-0000-0000000000e1','2026-12-01','USD');
SELECT pg_temp.expect_error($$INSERT INTO invoice (client_id, invoice_type, retainer_id, period_start, currency) VALUES ('00000000-0000-0000-0000-0000000000c1','RETAINER','00000000-0000-0000-0000-0000000000e1','2026-12-01','USD')$$, 'duplicate retainer invoice for a period');

INSERT INTO project (id, project_code, client_id, name) VALUES ('00000000-0000-0000-0000-0000000000f1','PRJ-0001','00000000-0000-0000-0000-0000000000c1','P');
INSERT INTO expense_category (id, name) VALUES ('00000000-0000-0000-0000-0000000000f2','Software');
SELECT pg_temp.expect_error($$INSERT INTO task (project_id, title, created_by, status) VALUES ('00000000-0000-0000-0000-0000000000f1','t','00000000-0000-0000-0000-000000000001','DONE')$$, 'task done without completion date');
SELECT pg_temp.expect_error($$INSERT INTO quotation (title, currency) VALUES ('q','USD')$$, 'quotation with no lead or client');
SELECT pg_temp.expect_error($$INSERT INTO lead (name, status) VALUES ('x','LOST')$$, 'lost lead without reason');
SELECT pg_temp.expect_error($$INSERT INTO expense (category_id, expense_date, amount, currency, exchange_rate_to_pkr, amount_pkr, payment_method, description, created_by) VALUES ('00000000-0000-0000-0000-0000000000f2', current_date, 10, 'PKR', 2, 20, 'CASH', 'x', '00000000-0000-0000-0000-000000000001')$$, 'PKR expense with rate other than 1');

-- C-08: no CNIC or bank account/IBAN fields for employees anywhere in V1
DO $$ BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema = 'public'
             AND table_name IN ('app_user','employee_profile','invitation') AND (column_name ILIKE '%cnic%' OR column_name ILIKE '%iban%' OR column_name ILIKE '%account_number%'))
    THEN RAISE EXCEPTION 'FAIL: employee identity or bank fields exist'; END IF;
  RAISE NOTICE 'PASS: no CNIC/IBAN stored for employees';
END $$;

DO $$ BEGIN RAISE NOTICE 'ALL DATABASE CONSTRAINT TESTS PASSED'; END $$;
ROLLBACK;
