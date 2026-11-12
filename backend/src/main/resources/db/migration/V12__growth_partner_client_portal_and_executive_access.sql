-- Owner corrections of 7 Nov 2026 (docs/00 C-33, C-34).
--
-- 1. Growth Partners are CLIENTS, not referral partners. Referral concepts are removed:
--    lead/client attribution and the whole commission engine. A Growth Partner account now belongs
--    to exactly one client and sees only that client's data through the portal.
-- 2. The Executive profile receives the operational and financial permissions; only ownership and
--    critical security controls stay Founder-only.
-- 3. Client-facing visibility flags for portal content: task.client_visible, uploaded_file.client_visible,
--    project_comment.visibility.

-- ---- 1. remove referral / commission model -------------------------------------------------------
DROP TABLE commission;
DROP TABLE growth_partner_rule_assignment;
DROP TABLE commission_rule;

ALTER TABLE lead   DROP COLUMN growth_partner_id;
ALTER TABLE client DROP COLUMN growth_partner_id;

-- A portal account belongs to one client. Address and company live on the client record.
ALTER TABLE growth_partner_profile DROP COLUMN company_name;
ALTER TABLE growth_partner_profile DROP COLUMN country;
ALTER TABLE growth_partner_profile DROP COLUMN city;
ALTER TABLE growth_partner_profile ADD COLUMN client_id uuid NOT NULL REFERENCES client(id);
CREATE INDEX idx_gp_client ON growth_partner_profile (client_id);

-- ---- 2. portal visibility --------------------------------------------------------------------------
-- Tasks are internal unless the team marks them as relevant to the client (A-27).
ALTER TABLE task ADD COLUMN client_visible boolean NOT NULL DEFAULT false;
-- Project documents and client documents are internal unless shared (A-28). Deliverables are shown
-- once approved internally, independent of this flag.
ALTER TABLE uploaded_file ADD COLUMN client_visible boolean NOT NULL DEFAULT false;
-- Project conversation: INTERNAL notes for the team, CLIENT messages shared with the Growth Partner.
ALTER TABLE project_comment ADD COLUMN visibility varchar(10) NOT NULL DEFAULT 'INTERNAL'
  CHECK (visibility IN ('INTERNAL','CLIENT'));
CREATE INDEX idx_project_comment_client ON project_comment (project_id, created_at DESC) WHERE visibility = 'CLIENT';

-- ---- 3. permission catalogue -----------------------------------------------------------------------
DELETE FROM user_permission_grant WHERE permission_code IN
  ('COMMISSION_RULE_MANAGE','COMMISSION_DECIDE','GP_LEAD_SUBMIT','GP_LEAD_VIEW_OWN','GP_CONVERSION_VIEW_OWN','GP_COMMISSION_VIEW_OWN');
DELETE FROM profile_permission WHERE permission_code IN
  ('COMMISSION_RULE_MANAGE','COMMISSION_DECIDE','GP_LEAD_SUBMIT','GP_LEAD_VIEW_OWN','GP_CONVERSION_VIEW_OWN','GP_COMMISSION_VIEW_OWN');
DELETE FROM permission WHERE code IN
  ('COMMISSION_RULE_MANAGE','COMMISSION_DECIDE','GP_LEAD_SUBMIT','GP_LEAD_VIEW_OWN','GP_CONVERSION_VIEW_OWN','GP_COMMISSION_VIEW_OWN');

-- Operational and financial permissions move from Founder-only (F) to the Executive group (E).
-- Still F: ownership, security configuration, access/permission management, everyone's sessions,
-- bank account details (printed on invoices; changing them redirects client payments), and expense
-- approval (separation of duties: the Executive records, the Founder approves; A-29).
UPDATE permission SET permission_group = 'E', founder_only = false WHERE code IN
  ('EMPLOYEE_ACCOUNT_MANAGE','AUDIT_LOG_VIEW','COMPANY_SETTINGS_MANAGE','INVOICE_MANAGE','PAYMENT_MANAGE','CREDIT_NOTE_MANAGE',
   'RETAINER_MANAGE','QUOTATION_CONVERT','EXPENSE_MANAGE');
UPDATE permission SET description = 'Company profile, tax default, document numbering, currencies' WHERE code = 'COMPANY_SETTINGS_MANAGE';
UPDATE permission SET description = 'Read invoices, payments, retainers and expenses' WHERE code = 'FINANCE_VIEW';
UPDATE permission SET description = 'Invite and manage Growth Partner (client portal) accounts' WHERE code = 'GROWTH_PARTNER_MANAGE';

INSERT INTO permission (code, permission_group, description, founder_only) VALUES
  ('BANK_ACCOUNT_MANAGE','F','Bank accounts printed on invoices',true),
  ('PORTAL_PROJECT_VIEW','G','Own projects, milestones, shared tasks, approved deliverables, shared documents',false),
  ('PORTAL_BILLING_VIEW','G','Own invoices, payments, payment proofs and receipts',false),
  ('PORTAL_MESSAGE','G','Read and send project messages with the team',false);

-- Rebuild profile mappings from the groups (F = Founder only, E = Founder + Executive, S = all employees, G = Growth Partner).
DELETE FROM profile_permission;
INSERT INTO profile_permission (profile_key, permission_code) SELECT 'FOUNDER', code FROM permission WHERE permission_group IN ('F','E','S');
INSERT INTO profile_permission (profile_key, permission_code) SELECT 'EMPLOYEE_EXECUTIVE', code FROM permission WHERE permission_group IN ('E','S');
INSERT INTO profile_permission (profile_key, permission_code) SELECT 'EMPLOYEE_STANDARD', code FROM permission WHERE permission_group = 'S';
INSERT INTO profile_permission (profile_key, permission_code) SELECT 'GROWTH_PARTNER', code FROM permission WHERE permission_group = 'G' OR code = 'SELF_SERVICE';

-- Grants made earlier for permissions that are now part of the Executive profile stay valid; a grant
-- of a permission that is now Founder-only cannot exist (it was never grantable).
