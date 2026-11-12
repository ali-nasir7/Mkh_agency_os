-- Reference data. Values come from the brand book (BB) and the owner's reference invoice (S-INV).
INSERT INTO currency (code, name, symbol) VALUES
  ('PKR','Pakistani Rupee','Rs'), ('USD','US Dollar','$'), ('CAD','Canadian Dollar','C$'), ('AED','UAE Dirham','AED');

INSERT INTO company_settings (id, legal_name, display_name, city, country, website, founder_display_name, founder_title, base_currency)
VALUES (1, 'MKH Digital Solution (SMC-Private) Limited', 'MKH Digital Solution Private Limited', 'Karachi', 'Pakistan',
        'mkhdigitalsolution.com', 'Mohammad Kashan Hamid', 'Founder, MKH Digital Solution Pvt-Ltd', 'PKR');

INSERT INTO bank_account (label, account_title, bank_name, account_number, iban, currency, is_default)
VALUES ('HBL main account', 'MKH DIGITAL SOLUTION PVT LTD', 'HABIB BANK LIMITED (HBL)', '04007903090603', 'PK45HABB0004007903090603', 'PKR', true);

-- Invoice numbers continue after the last issued invoice (No. 210, S-INV).
INSERT INTO document_sequence (name, prefix, next_value, padding) VALUES
  ('INVOICE', '', 211, 0), ('QUOTATION', '', 1, 0), ('CREDIT_NOTE', 'CN-', 1, 4),
  ('CLIENT', 'CL-', 1, 4), ('PROJECT', 'PRJ-', 1, 4), ('RETAINER', 'RET-', 1, 4),
  ('EMPLOYEE', 'EMP-', 1, 3), ('GROWTH_PARTNER', 'GP-', 1, 3);

INSERT INTO lead_source (name, sort_order) VALUES
  ('Website',1),('Contact Form',2),('Referral',3),('Google',4),('LinkedIn',5),('Manual Entry',6),('Campaign',7),('Other',8);

-- Brand book p.7: five services, in this order. Icons per BB p.21.
INSERT INTO service_category (name, icon_key, sort_order) VALUES
  ('Website Development','monitor',1),('Custom Software','code',2),('Meta Marketing','target',3),
  ('Graphic Designing','pen',4),('Video Editing','play',5);

-- Permission catalogue (docs/05 §2)
INSERT INTO permission (code, permission_group, description, founder_only) VALUES
  ('OWNERSHIP_MANAGE','F','Founder account, ownership transfer, bootstrap',true),
  ('SECURITY_CONFIG_MANAGE','F','Authentication and security configuration',true),
  ('ACCESS_MANAGE','F','Access levels and individual permission grants',true),
  ('EMPLOYEE_ACCOUNT_MANAGE','F','Create employees, designation, department, account status',true),
  ('SESSION_MANAGE_ALL','F','View and revoke other users'' sessions',true),
  ('AUDIT_LOG_VIEW','F','Security and financial audit log',true),
  ('COMPANY_SETTINGS_MANAGE','F','Company profile, bank accounts, tax default, numbering, currencies',true),
  ('INVOICE_MANAGE','F','Create, issue and cancel invoices',true),
  ('PAYMENT_MANAGE','F','Record and void payments',true),
  ('CREDIT_NOTE_MANAGE','F','Issue credit notes',true),
  ('RETAINER_MANAGE','F','Create and change retainers',true),
  ('QUOTATION_CONVERT','F','Convert accepted quotations to invoices and retainers',true),
  ('EXPENSE_MANAGE','F','Record and edit expenses',true),
  ('EXPENSE_APPROVE','F','Approve or reject expenses',true),
  ('COMMISSION_RULE_MANAGE','F','Commission rules and assignments',true),
  ('COMMISSION_DECIDE','F','Approve, reject and mark commissions paid',true),
  ('PROJECT_MANAGE_ALL','E','Manage every project',false),
  ('TASK_MANAGE_ALL','E','Manage every task',false),
  ('EMPLOYEE_VIEW_ALL','E','Employee directory, workload and activity',false),
  ('EMPLOYEE_ASSIGNMENT_MANAGE','E','Assign employees to projects and work',false),
  ('GROWTH_PARTNER_MANAGE','E','Invite and manage Growth Partners',false),
  ('LEAD_MANAGE_ALL','E','Manage every lead',false),
  ('CLIENT_MANAGE','E','Create and edit clients',false),
  ('CATALOG_MANAGE','E','Services and packages',false),
  ('QUOTATION_MANAGE','E','Draft, send, reject and cancel quotations',false),
  ('FINANCE_VIEW','E','Read invoices, payments, retainers, expenses, commissions',false),
  ('FINANCE_REPORT_VIEW','E','Financial reports and exports',false),
  ('ADMIN_DASHBOARD_VIEW','E','Management dashboard',false),
  ('REFERENCE_DATA_MANAGE','E','Lead sources, departments, expense categories',false),
  ('EMAIL_DELIVERY_MANAGE','E','Email delivery monitoring, retry, test email',false),
  ('GLOBAL_SEARCH_ALL','E','Search across all records',false),
  ('WORK_VIEW_OWN','S','Own projects, tasks and dashboard',false),
  ('TASK_UPDATE_OWN','S','Update own tasks',false),
  ('PROJECT_CONTRIBUTE','S','Comment and deliver on member projects',false),
  ('LEAD_WORK_ASSIGNED','S','Work assigned leads',false),
  ('CLIENT_VIEW_RELATED','S','Read related clients',false),
  ('SELF_SERVICE','S','Own profile, password, sessions, notifications',false),
  ('GP_LEAD_SUBMIT','G','Submit leads',false),
  ('GP_LEAD_VIEW_OWN','G','Own leads',false),
  ('GP_CONVERSION_VIEW_OWN','G','Own conversions',false),
  ('GP_COMMISSION_VIEW_OWN','G','Own commissions',false);

INSERT INTO profile_permission (profile_key, permission_code)
  SELECT 'FOUNDER', code FROM permission WHERE permission_group IN ('F','E','S');
INSERT INTO profile_permission (profile_key, permission_code)
  SELECT 'EMPLOYEE_EXECUTIVE', code FROM permission WHERE permission_group IN ('E','S');
INSERT INTO profile_permission (profile_key, permission_code)
  SELECT 'EMPLOYEE_STANDARD', code FROM permission WHERE permission_group = 'S';
INSERT INTO profile_permission (profile_key, permission_code)
  SELECT 'GROWTH_PARTNER', code FROM permission WHERE permission_group = 'G' OR code = 'SELF_SERVICE';
