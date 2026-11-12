import { useQuery } from '@tanstack/react-query';
import { Link, Navigate } from 'react-router';
import { Bar, BarChart, CartesianGrid, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { KpiTile, PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api } from '@/lib/api/client';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate, formatNumber } from '@/lib/format';
import { pkr, type Amount } from '@/lib/money';
import { P } from '@/lib/permissions';

interface Count { key: string; count: number }
interface Month { month: string; invoicedPkr: Amount; collectedPkr: Amount; expensesPkr: Amount }
interface Breakdown { id: string | null; name: string; invoicedPkr: Amount; collectedPkr: Amount; outstandingPkr: Amount }
interface Summary { invoicedPkr: Amount; netInvoicedPkr: Amount; collectedPkr: Amount; expensesPkr: Amount; netCashPkr: Amount; outstandingPkr: Amount;
  overduePkr: Amount; overdueCount: number; retainerRunRatePkr: Amount }
interface Admin { totalLeads: number; newLeadsThisMonth: number; activeProjects: number; completedProjectsThisMonth: number; activeClients: number;
  delayedProjects: number; overdueTasks: number; financeThisMonth: Summary | null; monthlyRevenue: Month[]; leadFunnel: Count[]; projectStatus: Count[];
  revenueByService: Breakdown[]; leadSources: Count[];
  employeeWorkload: { userId: string; name: string; openTasks: number; overdueTasks: number; activeProjects: number }[];
  activePortalAccounts: number }
interface TaskItem { id: string; title: string; projectId: string; projectName: string; status: string; priority: string; dueDate: string | null }
interface Employee { openTasks: number; overdueTasks: number; dueThisWeek: number;
  projects: { id: string; code: string; name: string; status: string; expectedDeliveryDate: string | null; role: string; openTasks: number }[];
  tasks: TaskItem[]; upcoming: TaskItem[]; overdue: TaskItem[] }

const INK = 'var(--color-ink)';
const RED = 'var(--color-mkh-red)';
const STEEL = 'var(--color-steel)';
const num = (a: Amount) => (a === null || a === undefined ? 0 : Number(a));
const compact = (n: number) => new Intl.NumberFormat('en-US', { notation: 'compact', maximumFractionDigits: 1 }).format(n);

export function DashboardPage() {
  const { can, me } = useAuth();
  if (can(P.ADMIN_DASHBOARD_VIEW)) return <AdminDashboard />;
  if (me?.profile === 'GROWTH_PARTNER') return <Navigate to="/portal" replace />;
  return <EmployeeDashboard />;
}

function Loading() {
  return <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">{Array.from({ length: 8 }, (_, i) => <Skeleton key={i} className="h-28" />)}</div>;
}

function AdminDashboard() {
  const q = useQuery({ queryKey: ['dashboard', 'admin'], queryFn: () => api<Admin>('/dashboards/admin') });
  return (
    <>
      <PageHeader title="Dashboard" subtitle="Live figures from leads, projects, invoices and payments." />
      {q.error ? <ErrorState error={q.error} onRetry={() => void q.refetch()} /> : !q.data ? <Loading /> : <AdminBody d={q.data} />}
    </>
  );
}

function AdminBody({ d }: { d: Admin }) {
  const f = d.financeThisMonth;
  return (
    <div className="flex flex-col gap-6">
      {f && (
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <KpiTile label="Invoiced this month" value={pkr(f.netInvoicedPkr)} summary="After credit notes, at issue-date rates" />
          <KpiTile label="Collected this month" value={pkr(f.collectedPkr)} summary="Payments received, at payment rates" />
          <KpiTile label="Outstanding" value={pkr(f.outstandingPkr)} summary={`${pkr(f.overduePkr)} overdue across ${f.overdueCount} invoice(s)`} />
          <KpiTile label="Retainer run-rate" value={pkr(f.retainerRunRatePkr)} summary="Estimate per month at latest rates" />
        </div>
      )}
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <KpiTile label="Total leads" value={formatNumber(d.totalLeads)} summary={`${formatNumber(d.newLeadsThisMonth)} new this month`} />
        <KpiTile label="Active clients" value={formatNumber(d.activeClients)} />
        <KpiTile label="Active projects" value={formatNumber(d.activeProjects)} summary={`${d.delayedProjects} delayed · ${d.completedProjectsThisMonth} completed this month`} />
        <KpiTile label="Overdue tasks" value={formatNumber(d.overdueTasks)} />
      </div>

      {f && d.monthlyRevenue.length > 0 && (
        <Section title="Invoiced, collected and expenses — last 12 months (PKR)">
          <div className="h-72" role="img" aria-label="Monthly invoiced, collected and expenses in PKR">
            <ResponsiveContainer width="100%" height="100%">
              <BarChart data={d.monthlyRevenue.map((m) => ({ month: m.month, Invoiced: num(m.invoicedPkr), Collected: num(m.collectedPkr), Expenses: num(m.expensesPkr) }))}>
                <CartesianGrid vertical={false} stroke="var(--color-line)" />
                <XAxis dataKey="month" tickLine={false} axisLine={false} fontSize={12} />
                <YAxis tickFormatter={compact} tickLine={false} axisLine={false} fontSize={12} width={48} />
                <Tooltip formatter={(v) => pkr(Number(v))} />
                <Legend />
                <Bar dataKey="Invoiced" fill={INK} radius={[3, 3, 0, 0]} />
                <Bar dataKey="Collected" fill={RED} radius={[3, 3, 0, 0]} />
                <Bar dataKey="Expenses" fill={STEEL} radius={[3, 3, 0, 0]} />
              </BarChart>
            </ResponsiveContainer>
          </div>
        </Section>
      )}

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
        <Section title="Lead pipeline">
          <CountBars rows={d.leadFunnel} link={(k) => `/leads?status=${k}`} />
        </Section>
        <Section title="Projects by status">
          <CountBars rows={d.projectStatus} link={(k) => `/projects?status=${k}`} />
        </Section>
        {f && (
          <Section title="Revenue by service — last 12 months">
            {d.revenueByService.length === 0 ? <p className="text-[14px] text-steel">No issued invoices yet.</p> : (
              <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Service</th><th className="pb-2 text-right">Invoiced</th><th className="pb-2 text-right">Collected</th></tr></thead>
                <tbody>{d.revenueByService.map((s) => <tr key={s.name} className="border-t border-line"><td className="py-2">{s.name}</td><td className="py-2 text-right tabular-nums">{pkr(s.invoicedPkr)}</td><td className="py-2 text-right tabular-nums">{pkr(s.collectedPkr)}</td></tr>)}</tbody></table>
            )}
          </Section>
        )}
        <Section title="Lead sources — last 12 months">
          <CountBars rows={d.leadSources} />
        </Section>
        <Section title="Team workload">
          {d.employeeWorkload.length === 0 ? <p className="text-[14px] text-steel">No active employees yet.</p> : (
            <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Employee</th><th className="pb-2 text-right">Open tasks</th><th className="pb-2 text-right">Overdue</th><th className="pb-2 text-right">Projects</th></tr></thead>
              <tbody>{d.employeeWorkload.map((w) => <tr key={w.userId} className="border-t border-line"><td className="py-2"><Link className="font-semibold hover:underline" to={`/team/employees/${w.userId}`}>{w.name}</Link></td><td className="py-2 text-right">{w.openTasks}</td><td className={`py-2 text-right ${w.overdueTasks ? 'font-semibold text-mkh-red' : ''}`}>{w.overdueTasks}</td><td className="py-2 text-right">{w.activeProjects}</td></tr>)}</tbody></table>
          )}
        </Section>
        <Section title="Client portal">
          <p className="text-[14px]"><span className="text-[24px] font-semibold tabular-nums">{d.activePortalAccounts}</span> active portal account{d.activePortalAccounts === 1 ? '' : 's'}.{' '}
            <Link className="font-semibold underline" to="/team/growth-partners">Manage Growth Partners</Link></p>
        </Section>
      </div>
    </div>
  );
}

function CountBars({ rows, link }: { rows: Count[]; link?: (key: string) => string }) {
  const max = Math.max(1, ...rows.map((r) => r.count));
  if (rows.length === 0) return <p className="text-[14px] text-steel">Nothing recorded yet.</p>;
  return (
    <ul className="flex flex-col gap-2">
      {rows.map((r) => {
        const label = humanize(r.key);
        const inner = (
          <>
            <span className="w-36 shrink-0 truncate text-[14px]">{label}</span>
            <span className="h-2.5 flex-1 rounded-full bg-wash"><span className="block h-2.5 rounded-full bg-ink" style={{ width: `${(r.count / max) * 100}%` }} /></span>
            <span className="w-10 text-right text-[14px] font-semibold tabular-nums">{r.count}</span>
          </>
        );
        return <li key={r.key}>{link ? <Link to={link(r.key)} className="flex items-center gap-3 hover:underline">{inner}</Link> : <div className="flex items-center gap-3">{inner}</div>}</li>;
      })}
    </ul>
  );
}

function TaskList({ tasks, empty }: { tasks: TaskItem[]; empty: string }) {
  if (tasks.length === 0) return <p className="text-[14px] text-steel">{empty}</p>;
  return (
    <ul className="divide-y divide-line">
      {tasks.map((t) => (
        <li key={t.id} className="flex items-center justify-between gap-3 py-2.5">
          <div className="min-w-0">
            <Link to={`/projects/${t.projectId}/tasks/${t.id}`} className="block truncate text-[14px] font-semibold hover:underline">{t.title}</Link>
            <p className="truncate text-[13px] text-steel">{t.projectName} · {humanize(t.priority)} priority{t.dueDate ? ` · due ${formatDate(t.dueDate)}` : ''}</p>
          </div>
          <Status value={t.status} />
        </li>
      ))}
    </ul>
  );
}

function EmployeeDashboard() {
  const q = useQuery({ queryKey: ['dashboard', 'me'], queryFn: () => api<Employee>('/dashboards/me') });
  const d = q.data;
  return (
    <>
      <PageHeader title="My work" subtitle="Your tasks and projects, most urgent first." />
      {q.error ? <ErrorState error={q.error} onRetry={() => void q.refetch()} /> : !d ? <Loading /> : (
        <div className="flex flex-col gap-6">
          <div className="grid grid-cols-3 gap-4">
            <KpiTile label="Open tasks" value={formatNumber(d.openTasks)} />
            <KpiTile label="Due in 7 days" value={formatNumber(d.dueThisWeek)} />
            <KpiTile label="Overdue" value={formatNumber(d.overdueTasks)} />
          </div>
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            {d.overdue.length > 0 && <Section title="Overdue"><TaskList tasks={d.overdue} empty="" /></Section>}
            <Section title="Due this week"><TaskList tasks={d.upcoming} empty="Nothing due in the next 7 days." /></Section>
            <Section title="All my open tasks"><TaskList tasks={d.tasks} empty="No open tasks assigned to you." /></Section>
            <Section title="My projects">
              {d.projects.length === 0 ? <p className="text-[14px] text-steel">You are not on any active project.</p> : (
                <ul className="divide-y divide-line">{d.projects.map((p) => (
                  <li key={p.id} className="flex items-center justify-between gap-3 py-2.5">
                    <div className="min-w-0"><Link to={`/projects/${p.id}`} className="block truncate text-[14px] font-semibold hover:underline">{p.name}</Link>
                      <p className="text-[13px] text-steel">{p.code} · {humanize(p.role)} · {p.openTasks} open task(s){p.expectedDeliveryDate ? ` · due ${formatDate(p.expectedDeliveryDate)}` : ''}</p></div>
                    <Status value={p.status} />
                  </li>))}</ul>
              )}
            </Section>
          </div>
        </div>
      )}
    </>
  );
}
