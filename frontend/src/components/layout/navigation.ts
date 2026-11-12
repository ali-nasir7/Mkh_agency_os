import { BarChart3, BriefcaseBusiness, Building2, CheckSquare, Columns3, FileSignature, FileText, FolderKanban, FolderOpen, Handshake, Home, LayoutDashboard, Package,
  Receipt, Repeat, ScrollText, Banknote, Settings, Target, UserRound, Users, Wallet, type LucideIcon } from 'lucide-react';
import { P, type PermissionRequirement } from '@/lib/permissions';

export interface NavItem { label: string; path: string; icon: LucideIcon; requires: PermissionRequirement }
export interface NavGroup { label: string; items: NavItem[] }

/**
 * Navigation is built from the caller's permissions (docs/05 §7). Hiding an item is convenience only:
 * every route is also refused by the API for users without the permission.
 */
export const NAVIGATION: NavGroup[] = [
  // Client portal (Growth Partner accounts, C-33). Staff never hold PORTAL_* permissions, so these items appear only for portal users.
  { label: 'Portal', items: [
    { label: 'Home', path: '/portal', icon: Home, requires: [P.PORTAL_PROJECT_VIEW, P.PORTAL_BILLING_VIEW] },
    { label: 'Projects', path: '/portal/projects', icon: FolderKanban, requires: P.PORTAL_PROJECT_VIEW },
    { label: 'Documents', path: '/portal/documents', icon: FolderOpen, requires: [P.PORTAL_PROJECT_VIEW, P.PORTAL_BILLING_VIEW] },
    { label: 'Invoices', path: '/portal/invoices', icon: FileText, requires: P.PORTAL_BILLING_VIEW },
    { label: 'Payments', path: '/portal/payments', icon: Receipt, requires: P.PORTAL_BILLING_VIEW },
    { label: 'Company', path: '/portal/account', icon: Building2, requires: [P.PORTAL_PROJECT_VIEW, P.PORTAL_BILLING_VIEW] },
  ] },
  { label: 'Overview', items: [
    { label: 'Dashboard', path: '/dashboard', icon: LayoutDashboard, requires: [P.ADMIN_DASHBOARD_VIEW, P.WORK_VIEW_OWN] },
  ] },
  { label: 'Sales', items: [
    { label: 'Leads', path: '/leads', icon: Target, requires: [P.LEAD_MANAGE_ALL, P.LEAD_WORK_ASSIGNED] },
    { label: 'Lead board', path: '/leads/board', icon: Columns3, requires: [P.LEAD_MANAGE_ALL, P.LEAD_WORK_ASSIGNED] },
    { label: 'Quotations', path: '/sales/quotations', icon: FileSignature, requires: [P.QUOTATION_MANAGE, P.FINANCE_VIEW] },
    { label: 'Clients', path: '/clients', icon: BriefcaseBusiness, requires: [P.CLIENT_MANAGE, P.CLIENT_VIEW_RELATED] },
  ] },
  { label: 'Delivery', items: [
    { label: 'Projects', path: '/projects', icon: FolderKanban, requires: [P.PROJECT_MANAGE_ALL, P.WORK_VIEW_OWN] },
    { label: 'My tasks', path: '/tasks', icon: CheckSquare, requires: [P.TASK_UPDATE_OWN, P.TASK_MANAGE_ALL] },
    { label: 'Task board', path: '/tasks/board', icon: Columns3, requires: [P.TASK_UPDATE_OWN, P.TASK_MANAGE_ALL] },
  ] },
  { label: 'Money', items: [
    { label: 'Invoices', path: '/billing/invoices', icon: FileText, requires: P.FINANCE_VIEW },
    { label: 'Retainers', path: '/billing/retainers', icon: Repeat, requires: P.FINANCE_VIEW },
    { label: 'Expenses', path: '/finance/expenses', icon: Wallet, requires: [P.FINANCE_VIEW, P.EXPENSE_MANAGE] },
    { label: 'Reports', path: '/finance/reports', icon: BarChart3, requires: P.FINANCE_REPORT_VIEW },
  ] },
  { label: 'Team', items: [
    { label: 'Employees', path: '/team/employees', icon: Users, requires: P.EMPLOYEE_VIEW_ALL },
    { label: 'Growth Partners', path: '/team/growth-partners', icon: Handshake, requires: P.GROWTH_PARTNER_MANAGE },
    { label: 'Payroll', path: '/payroll', icon: Banknote, requires: P.PAYROLL_MANAGE },
  ] },
  { label: 'Setup', items: [
    { label: 'Services', path: '/catalog', icon: Package, requires: P.CATALOG_MANAGE },
    { label: 'Audit log', path: '/audit', icon: ScrollText, requires: P.AUDIT_LOG_VIEW },
    { label: 'Settings', path: '/settings', icon: Settings, requires: [P.COMPANY_SETTINGS_MANAGE, P.REFERENCE_DATA_MANAGE, P.EMAIL_DELIVERY_MANAGE] },
    { label: 'My payslips', path: '/payslips', icon: Receipt, requires: P.PAYSLIP_VIEW_OWN },
    { label: 'My account', path: '/account', icon: UserRound, requires: P.SELF_SERVICE },
  ] },
];

