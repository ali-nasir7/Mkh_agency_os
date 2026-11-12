import { useQuery } from '@tanstack/react-query';
import { Download } from 'lucide-react';
import { useState } from 'react';
import { Bar, BarChart, CartesianGrid, Legend, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts';
import { Button } from '@/components/ui/Button';
import { TextField } from '@/components/ui/Field';
import { KpiTile, PageHeader, Section } from '@/components/ui/PageHeader';
import { ErrorState, Skeleton } from '@/components/ui/States';
import { humanize } from '@/components/ui/StatusBadge';
import { api, download } from '@/lib/api/client';
import { money, pkr, type Amount } from '@/lib/money';

interface Summary { from: string; to: string; invoicedPkr: Amount; creditNotesPkr: Amount; netInvoicedPkr: Amount; collectedPkr: Amount; expensesPkr: Amount; netCashPkr: Amount;
  netAccrualPkr: Amount; outstandingPkr: Amount; overduePkr: Amount; overdueCount: number; retainerRunRatePkr: Amount; exchangeDifferencePkr: Amount;
  byType: { invoiceType: string; invoicedPkr: Amount; collectedPkr: Amount }[] }
interface Breakdown { id: string | null; name: string; invoicedPkr: Amount; collectedPkr: Amount; outstandingPkr: Amount }

const today = () => new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Karachi' }).format(new Date());
const monthStart = () => `${today().slice(0, 8)}01`;
const n = (a: Amount) => Number(a ?? 0);

/** Finance reports (FIN-04). Every figure is PKR, defined in docs/02 §3; invoiced, collected and outstanding are never mixed. */
export function ReportsPage() {
  const [range, setRange] = useState({ from: monthStart(), to: today() });
  const [applied, setApplied] = useState(range);
  const query = { from: applied.from, to: applied.to };
  const summary = useQuery({ queryKey: ['reports', 'summary', query], queryFn: () => api<Summary>('/reports/finance/summary', { query }) });
  const monthly = useQuery({ queryKey: ['reports', 'monthly', applied.to], queryFn: () => api<{ month: string; invoicedPkr: Amount; collectedPkr: Amount; expensesPkr: Amount }[]>('/reports/finance/monthly', { query: { months: 12, end: applied.to } }) });
  const byService = useQuery({ queryKey: ['reports', 'service', query], queryFn: () => api<Breakdown[]>('/reports/finance/by-service', { query }) });
  const byClient = useQuery({ queryKey: ['reports', 'client', query], queryFn: () => api<Breakdown[]>('/reports/finance/by-client', { query: { ...query, limit: 15 } }) });
  const expenses = useQuery({ queryKey: ['reports', 'expenses', query], queryFn: () => api<{ id: string; name: string; amountPkr: Amount; count: number }[]>('/reports/finance/expenses-by-category', { query }) });
  const currencies = useQuery({ queryKey: ['reports', 'currency'], queryFn: () => api<{ currency: string; outstanding: Amount; outstandingPkr: Amount; invoices: number }[]>('/reports/finance/outstanding-by-currency') });
  const s = summary.data;
  const exp = (report: string) => void download('/reports/finance/export', { report, ...query });

  return (
    <>
      <PageHeader title="Reports" subtitle="All amounts in PKR: invoices at their issue-date rate, payments and expenses at their own recorded rates." />
      <form className="mb-6 flex flex-wrap items-end gap-3" onSubmit={(e) => { e.preventDefault(); setApplied(range); }}>
        <div className="w-44"><TextField label="From" type="date" value={range.from} onChange={(e) => setRange((r) => ({ ...r, from: e.target.value }))} /></div>
        <div className="w-44"><TextField label="To" type="date" value={range.to} onChange={(e) => setRange((r) => ({ ...r, to: e.target.value }))} /></div>
        <Button type="submit" variant="primary">Show</Button>
      </form>
      {summary.error ? <ErrorState error={summary.error} onRetry={() => void summary.refetch()} /> : !s ? <Skeleton className="h-40" /> : (
        <div className="flex flex-col gap-6">
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <KpiTile label="Invoiced (net of credit notes)" value={pkr(s.netInvoicedPkr)} summary={`${pkr(s.invoicedPkr)} issued, ${pkr(s.creditNotesPkr)} credited`} />
            <KpiTile label="Collected" value={pkr(s.collectedPkr)} summary="Payments received in the period" />
            <KpiTile label="Expenses" value={pkr(s.expensesPkr)} summary="Approved only" />
            <KpiTile label="Net cash" value={pkr(s.netCashPkr)} summary={`Collected minus expenses. Accrual view: ${pkr(s.netAccrualPkr)}`} />
            <KpiTile label="Outstanding now" value={pkr(s.outstandingPkr)} summary={`${pkr(s.overduePkr)} overdue (${s.overdueCount})`} />
            <KpiTile label="Retainer run-rate" value={pkr(s.retainerRunRatePkr)} summary="Estimate per month incl. tax" />
            <KpiTile label="Exchange difference" value={pkr(s.exchangeDifferencePkr)} summary="Foreign invoices fully paid in the period: received vs. issue rate" />
          </div>
          <Section title="By invoice type">
            <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Type</th><th className="pb-2 text-right">Invoiced</th><th className="pb-2 text-right">Collected</th></tr></thead>
              <tbody>{s.byType.map((t) => <tr key={t.invoiceType} className="border-t border-line"><td className="py-2">{humanize(t.invoiceType)}</td><td className="py-2 text-right tabular-nums">{pkr(t.invoicedPkr)}</td><td className="py-2 text-right tabular-nums">{pkr(t.collectedPkr)}</td></tr>)}</tbody></table>
          </Section>
          <Section title="Last 12 months" actions={<Button size="sm" icon={<Download size={14} />} onClick={() => exp('monthly')}>CSV</Button>}>
            {monthly.data && <div className="h-72" role="img" aria-label="Monthly invoiced, collected and expenses">
              <ResponsiveContainer width="100%" height="100%">
                <BarChart data={monthly.data.map((m) => ({ month: m.month, Invoiced: n(m.invoicedPkr), Collected: n(m.collectedPkr), Expenses: n(m.expensesPkr) }))}>
                  <CartesianGrid vertical={false} stroke="var(--color-line)" /><XAxis dataKey="month" tickLine={false} axisLine={false} fontSize={12} />
                  <YAxis tickFormatter={(v: number) => new Intl.NumberFormat('en-US', { notation: 'compact' }).format(v)} tickLine={false} axisLine={false} fontSize={12} width={48} />
                  <Tooltip formatter={(v) => pkr(Number(v))} /><Legend />
                  <Bar dataKey="Invoiced" fill="var(--color-ink)" radius={[3, 3, 0, 0]} /><Bar dataKey="Collected" fill="var(--color-mkh-red)" radius={[3, 3, 0, 0]} /><Bar dataKey="Expenses" fill="var(--color-steel)" radius={[3, 3, 0, 0]} />
                </BarChart>
              </ResponsiveContainer>
            </div>}
          </Section>
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
            <Section title="By service" actions={<Button size="sm" icon={<Download size={14} />} onClick={() => exp('by-service')}>CSV</Button>}>
              <BreakdownTable rows={byService.data} />
            </Section>
            <Section title="Top clients" actions={<Button size="sm" icon={<Download size={14} />} onClick={() => exp('by-client')}>CSV</Button>}>
              <BreakdownTable rows={byClient.data} />
            </Section>
            <Section title="Expenses by category" actions={<Button size="sm" icon={<Download size={14} />} onClick={() => exp('expenses-by-category')}>CSV</Button>}>
              {!expenses.data?.length ? <p className="text-[14px] text-steel">No approved expenses in this period.</p> : (
                <table className="w-full text-[14px]"><tbody>{expenses.data.map((c) => <tr key={c.id} className="border-t border-line first:border-0"><td className="py-2">{c.name} <span className="text-steel">({c.count})</span></td><td className="py-2 text-right tabular-nums">{pkr(c.amountPkr)}</td></tr>)}</tbody></table>)}
            </Section>
            <Section title="Outstanding by currency">
              {!currencies.data?.length ? <p className="text-[14px] text-steel">Nothing outstanding.</p> : (
                <table className="w-full text-[14px]"><tbody>{currencies.data.map((c) => <tr key={c.currency} className="border-t border-line first:border-0"><td className="py-2">{c.currency} <span className="text-steel">({c.invoices} invoices)</span></td><td className="py-2 text-right tabular-nums">{money(c.outstanding, c.currency)}</td><td className="py-2 text-right tabular-nums text-steel">{pkr(c.outstandingPkr)}</td></tr>)}</tbody></table>)}
            </Section>
          </div>
        </div>
      )}
    </>
  );
}

function BreakdownTable({ rows }: { rows?: Breakdown[] }) {
  if (!rows) return <Skeleton className="h-24" />;
  if (rows.length === 0) return <p className="text-[14px] text-steel">Nothing in this period.</p>;
  return (
    <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Name</th><th className="pb-2 text-right">Invoiced</th><th className="pb-2 text-right">Collected</th><th className="pb-2 text-right">Outstanding</th></tr></thead>
      <tbody>{rows.map((r) => <tr key={r.name} className="border-t border-line"><td className="py-2">{r.name}</td><td className="py-2 text-right tabular-nums">{pkr(r.invoicedPkr)}</td><td className="py-2 text-right tabular-nums">{pkr(r.collectedPkr)}</td><td className="py-2 text-right tabular-nums">{pkr(r.outstandingPkr)}</td></tr>)}</tbody></table>
  );
}
