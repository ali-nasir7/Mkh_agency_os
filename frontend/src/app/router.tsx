import { lazy, Suspense, type ComponentType, type ReactNode } from 'react';
import { createBrowserRouter, Navigate } from 'react-router';
import { AppShell } from '@/components/layout/AppShell';
import { Skeleton } from '@/components/ui/States';
import { AccountPage, ForcedPasswordChangePage } from '@/features/account/AccountPage';
import { AcceptInvitationPage, ForgotPasswordPage, ResetPasswordPage, VerifyEmailPage } from '@/features/auth/PasswordPages';
import { homePath } from '@/features/landing/doors';
import { useAuth } from '@/lib/auth/AuthContext';
import { P, type PermissionRequirement } from '@/lib/permissions';
import { RequireAuth, RequirePermission } from '@/routes/guards';
import { NotFoundPage } from './NotFoundPage';

/** Route-level code splitting: each module's screens load on first visit. */
function page<T>(load: () => Promise<T>, name: keyof T) {
  return lazy(async () => ({ default: (await load())[name] as ComponentType }));
}
const L = {
  Landing: page(() => import('@/features/landing/LandingPage'), 'LandingPage'),
  PortalLogin: page(() => import('@/features/landing/PortalLoginPage'), 'PortalLoginPage'),
  Dashboard: page(() => import('@/features/dashboard/DashboardPage'), 'DashboardPage'),
  Leads: page(() => import('@/features/leads/LeadsPage'), 'LeadsPage'),
  LeadDetail: page(() => import('@/features/leads/LeadDetailPage'), 'LeadDetailPage'),
  LeadImport: page(() => import('@/features/leads/LeadImportPage'), 'LeadImportPage'),
  LeadBoard: page(() => import('@/features/leads/LeadsPage'), 'LeadBoardPage'),
  Clients: page(() => import('@/features/clients/ClientsPages'), 'ClientsPage'),
  ClientDetail: page(() => import('@/features/clients/ClientsPages'), 'ClientDetailPage'),
  Projects: page(() => import('@/features/projects/ProjectsPage'), 'ProjectsPage'),
  NewProject: page(() => import('@/features/projects/ProjectsPage'), 'NewProjectPage'),
  ProjectDetail: page(() => import('@/features/projects/ProjectDetailPage'), 'ProjectDetailPage'),
  Tasks: page(() => import('@/features/projects/TaskPages'), 'TasksPage'),
  TaskDetail: page(() => import('@/features/projects/TaskPages'), 'TaskDetailPage'),
  TaskBoard: page(() => import('@/features/projects/TaskPages'), 'TaskBoardPage'),
  TaskRedirect: page(() => import('@/features/projects/TaskRedirect'), 'TaskRedirect'),
  Quotations: page(() => import('@/features/billing/QuotationPages'), 'QuotationsPage'),
  QuotationEditor: page(() => import('@/features/billing/QuotationPages'), 'QuotationEditorPage'),
  QuotationDetail: page(() => import('@/features/billing/QuotationPages'), 'QuotationDetailPage'),
  Invoices: page(() => import('@/features/billing/InvoicePages'), 'InvoicesPage'),
  InvoiceEditor: page(() => import('@/features/billing/InvoicePages'), 'InvoiceEditorPage'),
  InvoiceDetail: page(() => import('@/features/billing/InvoicePages'), 'InvoiceDetailPage'),
  Retainers: page(() => import('@/features/billing/RetainerPages'), 'RetainersPage'),
  RetainerDetail: page(() => import('@/features/billing/RetainerPages'), 'RetainerDetailPage'),
  Expenses: page(() => import('@/features/finance/ExpensesPage'), 'ExpensesPage'),
  Payroll: page(() => import('@/features/payroll/PayrollPages'), 'PayrollPage'),
  MyPayslips: page(() => import('@/features/payroll/PayrollPages'), 'MyPayslipsPage'),
  Reports: page(() => import('@/features/finance/ReportsPage'), 'ReportsPage'),
  Employees: page(() => import('@/features/team/EmployeePages'), 'EmployeesPage'),
  EmployeeDetail: page(() => import('@/features/team/EmployeePages'), 'EmployeeDetailPage'),
  Partners: page(() => import('@/features/team/PartnerPages'), 'PartnersPage'),
  AuditLog: page(() => import('@/features/settings/AuditLogPage'), 'AuditLogPage'),
  PortalHome: page(() => import('@/features/portal/PortalPages'), 'PortalHomePage'),
  PortalProjects: page(() => import('@/features/portal/PortalPages'), 'PortalProjectsPage'),
  PortalProject: page(() => import('@/features/portal/PortalPages'), 'PortalProjectPage'),
  PortalDocuments: page(() => import('@/features/portal/PortalPages'), 'PortalDocumentsPage'),
  PortalInvoices: page(() => import('@/features/portal/PortalPages'), 'PortalInvoicesPage'),
  PortalInvoice: page(() => import('@/features/portal/PortalPages'), 'PortalInvoicePage'),
  PortalPayments: page(() => import('@/features/portal/PortalPages'), 'PortalPaymentsPage'),
  PortalAccount: page(() => import('@/features/portal/PortalPages'), 'PortalAccountPage'),
  Catalog: page(() => import('@/features/settings/CatalogPage'), 'CatalogPage'),
  Settings: page(() => import('@/features/settings/SettingsPage'), 'SettingsPage'),
};

/**
 * "/app" (and the landing page's original "/app/:role" links) open the signed-in user's own dashboard:
 * the first page their permissions allow (the portal home for Growth Partners). The :role part is ignored on
 * purpose; the server-side profile decides, never the URL.
 */
function RoleHome() {
  const { can } = useAuth();
  return <Navigate to={homePath(can)} replace />;
}

function publicPage(C: ComponentType): ReactNode {
  return <Suspense fallback={<div className="min-h-screen bg-ink" />}><C /></Suspense>;
}

function guard(requires: PermissionRequirement, C: ComponentType): ReactNode {
  return <RequirePermission requires={requires}><Suspense fallback={<Skeleton className="h-96" />}><C /></Suspense></RequirePermission>;
}

const LEADS = [P.LEAD_MANAGE_ALL, P.LEAD_WORK_ASSIGNED] as const;
const PORTAL = [P.PORTAL_PROJECT_VIEW, P.PORTAL_BILLING_VIEW] as const;
const WORK = [P.PROJECT_MANAGE_ALL, P.WORK_VIEW_OWN] as const;
const QUOTES = [P.QUOTATION_MANAGE, P.FINANCE_VIEW] as const;

export const routes = [
  // Official entry point: the MKH Portal landing page and its portal login (owner's design, docs/07).
  { path: '/', element: publicPage(L.Landing) },
  { path: '/login', element: publicPage(L.PortalLogin) }, // handles the signed-in case itself (see PortalLoginPage)
  { path: '/forgot-password', element: <ForgotPasswordPage /> },
  { path: '/reset-password', element: <ResetPasswordPage /> },
  { path: '/invitation/:token', element: <AcceptInvitationPage /> },
  { path: '/verify-email', element: <VerifyEmailPage /> },
  {
    element: <RequireAuth><AppShell /></RequireAuth>,
    children: [
      { path: 'app', element: <RoleHome /> },
      { path: 'app/:role', element: <RoleHome /> },
      { path: 'dashboard', element: guard([P.ADMIN_DASHBOARD_VIEW, P.WORK_VIEW_OWN], L.Dashboard) },
      { path: 'leads', element: guard(LEADS, L.Leads) },
      { path: 'leads/import', element: guard(P.LEAD_MANAGE_ALL, L.LeadImport) },
      { path: 'leads/board', element: guard(LEADS, L.LeadBoard) },
      { path: 'leads/:id', element: guard(LEADS, L.LeadDetail) },
      { path: 'clients', element: guard([P.CLIENT_MANAGE, P.CLIENT_VIEW_RELATED], L.Clients) },
      { path: 'clients/:id', element: guard([P.CLIENT_MANAGE, P.CLIENT_VIEW_RELATED, P.FINANCE_VIEW], L.ClientDetail) },
      { path: 'projects', element: guard(WORK, L.Projects) },
      { path: 'projects/new', element: guard(P.PROJECT_MANAGE_ALL, L.NewProject) },
      { path: 'projects/:id', element: guard(WORK, L.ProjectDetail) },
      { path: 'projects/:projectId/tasks/:taskId', element: guard(WORK, L.TaskDetail) },
      { path: 'tasks', element: guard([P.TASK_UPDATE_OWN, P.TASK_MANAGE_ALL], L.Tasks) },
      { path: 'tasks/board', element: guard([P.TASK_UPDATE_OWN, P.TASK_MANAGE_ALL], L.TaskBoard) },
      { path: 'tasks/:taskId', element: guard(WORK, L.TaskRedirect) },
      { path: 'sales/quotations', element: guard(QUOTES, L.Quotations) },
      { path: 'sales/quotations/new', element: guard(P.QUOTATION_MANAGE, L.QuotationEditor) },
      { path: 'sales/quotations/:id', element: guard(QUOTES, L.QuotationDetail) },
      { path: 'sales/quotations/:id/edit', element: guard(P.QUOTATION_MANAGE, L.QuotationEditor) },
      { path: 'billing/invoices', element: guard(P.FINANCE_VIEW, L.Invoices) },
      { path: 'billing/invoices/new', element: guard(P.INVOICE_MANAGE, L.InvoiceEditor) },
      { path: 'billing/invoices/:id', element: guard(P.FINANCE_VIEW, L.InvoiceDetail) },
      { path: 'billing/invoices/:id/edit', element: guard(P.INVOICE_MANAGE, L.InvoiceEditor) },
      { path: 'billing/retainers', element: guard(P.FINANCE_VIEW, L.Retainers) },
      { path: 'billing/retainers/:id', element: guard(P.FINANCE_VIEW, L.RetainerDetail) },
      { path: 'finance/expenses', element: guard([P.FINANCE_VIEW, P.EXPENSE_MANAGE], L.Expenses) },
      { path: 'finance/reports', element: guard(P.FINANCE_REPORT_VIEW, L.Reports) },
      { path: 'team/employees', element: guard(P.EMPLOYEE_VIEW_ALL, L.Employees) },
      { path: 'team/employees/:id', element: guard(P.EMPLOYEE_VIEW_ALL, L.EmployeeDetail) },
      { path: 'team/growth-partners', element: guard(P.GROWTH_PARTNER_MANAGE, L.Partners) },
      { path: 'payroll', element: guard(P.PAYROLL_MANAGE, L.Payroll) },
      { path: 'payslips', element: guard(P.PAYSLIP_VIEW_OWN, L.MyPayslips) },
      { path: 'audit', element: guard(P.AUDIT_LOG_VIEW, L.AuditLog) },
      { path: 'portal', element: guard(PORTAL, L.PortalHome) },
      { path: 'portal/projects', element: guard(P.PORTAL_PROJECT_VIEW, L.PortalProjects) },
      { path: 'portal/projects/:id', element: guard(P.PORTAL_PROJECT_VIEW, L.PortalProject) },
      { path: 'portal/documents', element: guard(PORTAL, L.PortalDocuments) },
      { path: 'portal/invoices', element: guard(P.PORTAL_BILLING_VIEW, L.PortalInvoices) },
      { path: 'portal/invoices/:id', element: guard(P.PORTAL_BILLING_VIEW, L.PortalInvoice) },
      { path: 'portal/payments', element: guard(P.PORTAL_BILLING_VIEW, L.PortalPayments) },
      { path: 'portal/account', element: guard(PORTAL, L.PortalAccount) },
      { path: 'catalog', element: guard(P.CATALOG_MANAGE, L.Catalog) },
      { path: 'settings', element: guard([P.COMPANY_SETTINGS_MANAGE, P.REFERENCE_DATA_MANAGE, P.EMAIL_DELIVERY_MANAGE], L.Settings) },
      { path: 'account', element: <RequirePermission requires={P.SELF_SERVICE}><AccountPage /></RequirePermission> },
      { path: 'account/password', element: <ForcedPasswordChangePage /> },
      { path: '*', element: <NotFoundPage /> },
    ],
  },
];

export const router = createBrowserRouter(routes);
