package com.mkh.agencyos.common.security;

/**
 * Permission catalogue (docs/05 §2, seeded by migrations V9 and V12). Constants so they can be used in
 * {@code @PreAuthorize}: {@code @PreAuthorize(Perm.HAS + Perm.LEAD_MANAGE_ALL + Perm.END)}.
 */
public final class Perm {
    private Perm() { }

    public static final String HAS = "hasAuthority('";
    public static final String END = "')";

    // Group F: Founder-only (ownership and critical security controls, C-34)
    public static final String OWNERSHIP_MANAGE = "OWNERSHIP_MANAGE";
    public static final String SECURITY_CONFIG_MANAGE = "SECURITY_CONFIG_MANAGE";
    public static final String ACCESS_MANAGE = "ACCESS_MANAGE";
    public static final String SESSION_MANAGE_ALL = "SESSION_MANAGE_ALL";
    public static final String BANK_ACCOUNT_MANAGE = "BANK_ACCOUNT_MANAGE";
    public static final String EXPENSE_APPROVE = "EXPENSE_APPROVE";
    // Group E: Executive and Founder (operations, people and finance)
    public static final String EMPLOYEE_ACCOUNT_MANAGE = "EMPLOYEE_ACCOUNT_MANAGE";
    public static final String AUDIT_LOG_VIEW = "AUDIT_LOG_VIEW";
    public static final String COMPANY_SETTINGS_MANAGE = "COMPANY_SETTINGS_MANAGE";
    public static final String INVOICE_MANAGE = "INVOICE_MANAGE";
    public static final String PAYMENT_MANAGE = "PAYMENT_MANAGE";
    public static final String CREDIT_NOTE_MANAGE = "CREDIT_NOTE_MANAGE";
    public static final String RETAINER_MANAGE = "RETAINER_MANAGE";
    public static final String QUOTATION_CONVERT = "QUOTATION_CONVERT";
    public static final String EXPENSE_MANAGE = "EXPENSE_MANAGE";
    public static final String PROJECT_MANAGE_ALL = "PROJECT_MANAGE_ALL";
    public static final String TASK_MANAGE_ALL = "TASK_MANAGE_ALL";
    public static final String EMPLOYEE_VIEW_ALL = "EMPLOYEE_VIEW_ALL";
    public static final String EMPLOYEE_ASSIGNMENT_MANAGE = "EMPLOYEE_ASSIGNMENT_MANAGE";
    public static final String GROWTH_PARTNER_MANAGE = "GROWTH_PARTNER_MANAGE";
    public static final String LEAD_MANAGE_ALL = "LEAD_MANAGE_ALL";
    public static final String CLIENT_MANAGE = "CLIENT_MANAGE";
    public static final String CATALOG_MANAGE = "CATALOG_MANAGE";
    public static final String QUOTATION_MANAGE = "QUOTATION_MANAGE";
    public static final String FINANCE_VIEW = "FINANCE_VIEW";
    public static final String FINANCE_REPORT_VIEW = "FINANCE_REPORT_VIEW";
    public static final String ADMIN_DASHBOARD_VIEW = "ADMIN_DASHBOARD_VIEW";
    public static final String REFERENCE_DATA_MANAGE = "REFERENCE_DATA_MANAGE";
    public static final String EMAIL_DELIVERY_MANAGE = "EMAIL_DELIVERY_MANAGE";
    public static final String PAYROLL_MANAGE = "PAYROLL_MANAGE";
    public static final String GLOBAL_SEARCH_ALL = "GLOBAL_SEARCH_ALL";
    // Group S: Standard employee
    public static final String WORK_VIEW_OWN = "WORK_VIEW_OWN";
    public static final String TASK_UPDATE_OWN = "TASK_UPDATE_OWN";
    public static final String PROJECT_CONTRIBUTE = "PROJECT_CONTRIBUTE";
    public static final String LEAD_WORK_ASSIGNED = "LEAD_WORK_ASSIGNED";
    public static final String CLIENT_VIEW_RELATED = "CLIENT_VIEW_RELATED";
    public static final String SELF_SERVICE = "SELF_SERVICE";
    public static final String PAYSLIP_VIEW_OWN = "PAYSLIP_VIEW_OWN";
    // Group G: Growth Partner = client portal (C-33)
    public static final String PORTAL_PROJECT_VIEW = "PORTAL_PROJECT_VIEW";
    public static final String PORTAL_BILLING_VIEW = "PORTAL_BILLING_VIEW";
    public static final String PORTAL_MESSAGE = "PORTAL_MESSAGE";
}
