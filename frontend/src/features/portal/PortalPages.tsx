import { useQuery } from '@tanstack/react-query';
import { Download } from 'lucide-react';
import { Link, useNavigate, useParams } from 'react-router';
import { DetailList } from '@/components/common/DetailList';
import { Notes } from '@/components/common/Notes';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { KpiTile, PageHeader, Section } from '@/components/ui/PageHeader';
import { EmptyState, ErrorState, Skeleton } from '@/components/ui/States';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { Tabs } from '@/components/ui/Tabs';
import { api, download } from '@/lib/api/client';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDate, formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';
import { money, type Amount } from '@/lib/money';
import { P } from '@/lib/permissions';
import { fileSize } from '@/features/projects/types';

/*
 * Client portal for Growth Partner accounts (C-33). Every request goes to /api/v1/portal/..., where the server scopes
 * all data to the caller's own client. Nothing here filters data in the browser; the screens only show what the API returns.
 */

interface ProjectCard { id: string; projectCode: string; name: string; serviceName: string | null; status: string; progressPercent: number; startDate: string | null;
  expectedDeliveryDate: string | null; actualCompletionDate: string | null; projectManager: string | null; updatedAt: string }
interface ProjectView {
  project: ProjectCard; description: string | null;
  milestones: { id: string; title: string; description: string | null; dueDate: string | null; status: string; completedAt: string | null }[];
  tasks: { id: string; title: string; milestoneTitle: string | null; status: string; dueDate: string | null; completedAt: string | null }[];
  deliverables: { id: string; title: string; versionNo: number; fileId: string; fileName: string; sizeBytes: number; approvedAt: string | null }[];
  documents: PortalDocument[];
  messages: { id: string; author: string | null; fromClient: boolean; body: string; createdAt: string }[];
  history: { toStatus: string; changedAt: string }[];
}
interface PortalDocument { id: string; fileName: string; contentType: string; sizeBytes: number; sharedAt: string }
interface InvoiceCard { id: string; number: string; currency: string; status: string; issueDate: string; dueDate: string; total: Amount; amountPaid: Amount;
  amountCredited: Amount; balanceDue: Amount; projectName: string | null }
interface PortalPayment { id: string; invoiceId: string; invoiceNumber: string; paymentDate: string; amount: Amount; currency: string; method: string; reference: string | null; hasProof: boolean }
interface InvoiceView {
  invoice: InvoiceCard; periodStart: string | null; periodEnd: string | null; subtotal: Amount; discountTotal: Amount; taxTotal: Amount; paymentInstructions: string | null;
  lines: { lineNo: number; description: string; quantity: Amount; unitPrice: Amount; discountAmount: Amount; taxRate: Amount; lineTotal: Amount }[];
  payments: PortalPayment[];
  creditNotes: { id: string; number: string; amount: Amount; currency: string; reason: string; issuedAt: string; hasPdf: boolean }[];
}
interface Dashboard { activeProjects: number; completedProjects: number; openInvoices: number; overdueInvoices: number;
  outstanding: { currency: string; balanceDue: Amount; invoices: number }[];
  upcomingMilestones: { projectId: string; projectName: string; milestone: string; dueDate: string | null }[];
  recentMessages: { projectId: string; projectName: string; author: string | null; fromClient: boolean; body: string; createdAt: string }[] }
interface Account { fullName: string; email: string; phone: string | null; partnerCode: string; lastLoginAt: string | null; memberSince: string;
  client: { clientCode: string; name: string; company: string | null; email: string | null; phone: string | null; addressLine1: string | null; addressLine2: string | null;
    city: string | null; country: string | null; postalCode: string | null; taxLabel: string | null; taxNumber: string | null; defaultCurrency: string } }

const method = (m: string) => humanize(m);

export function PortalHomePage() {
  const { can } = useAuth();
  const q = useQuery({ queryKey: ['portal', 'dashboard'], queryFn: () => api<Dashboard>('/portal/dashboard') });
  const account = useQuery({ queryKey: ['portal', 'account'], queryFn: () => api<Account>('/portal/account') });
  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data;
  const company = account.data ? account.data.client.company ?? account.data.client.name : '';
  return (
    <>
      <PageHeader title={company ? `Welcome, ${company}` : 'Welcome'} subtitle="Your projects, documents, invoices and payments with MKH Digital Solution." />
      <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <KpiTile label="Active projects" value={String(d.activeProjects)} summary={`${d.completedProjects} completed`} />
        {can(P.PORTAL_BILLING_VIEW) && <>
          <KpiTile label="Open invoices" value={String(d.openInvoices)} summary={d.overdueInvoices ? `${d.overdueInvoices} overdue` : 'None overdue'} />
          {d.outstanding.length === 0 ? <KpiTile label="Balance due" value="Nothing due" /> : d.outstanding.map((o) => (
            <KpiTile key={o.currency} label={`Balance due (${o.currency})`} value={money(o.balanceDue, o.currency)} summary={`${o.invoices} invoice(s)`} />))}
        </>}
      </div>
      <div className="mt-6 grid grid-cols-1 gap-6 lg:grid-cols-2">
        <Section title="Coming up">
          {d.upcomingMilestones.length === 0 ? <p className="text-[14px] text-steel">No open milestones.</p> : (
            <ul className="divide-y divide-line">{d.upcomingMilestones.map((m, i) => (
              <li key={i} className="flex items-center justify-between py-2 text-[14px]"><span><span className="font-semibold">{m.milestone}</span> <Link className="text-steel hover:underline" to={`/portal/projects/${m.projectId}`}>· {m.projectName}</Link></span>
                <span>{formatDate(m.dueDate)}</span></li>))}</ul>)}
        </Section>
        <Section title="Recent messages">
          {d.recentMessages.length === 0 ? <p className="text-[14px] text-steel">No messages yet.</p> : (
            <ul className="flex flex-col gap-3">{d.recentMessages.map((m, i) => (
              <li key={i} className="rounded-[6px] border border-line p-3 text-[14px]"><p className="line-clamp-3 whitespace-pre-wrap">{m.body}</p>
                <p className="mt-1 text-[13px] text-steel">{m.fromClient ? 'You' : m.author ?? 'MKH'} · <Link className="hover:underline" to={`/portal/projects/${m.projectId}`}>{m.projectName}</Link> · {formatDateTime(m.createdAt)}</p></li>))}</ul>)}
        </Section>
      </div>
    </>
  );
}

export function PortalProjectsPage() {
  const navigate = useNavigate();
  const q = useQuery({ queryKey: ['portal', 'projects'], queryFn: () => api<ProjectCard[]>('/portal/projects') });
  const columns: Column<ProjectCard>[] = [
    { id: 'name', header: 'Project', cell: (p) => <div><Link className="font-semibold hover:underline" to={`/portal/projects/${p.id}`}>{p.name}</Link><p className="text-[13px] text-steel">{p.projectCode}{p.serviceName ? ` · ${p.serviceName}` : ''}</p></div> },
    { id: 'status', header: 'Status', cell: (p) => <Status value={p.status} /> },
    { id: 'progress', header: 'Progress', cell: (p) => <Progress value={p.progressPercent} /> },
    { id: 'due', header: 'Expected delivery', cell: (p) => formatDate(p.actualCompletionDate ?? p.expectedDeliveryDate) },
  ];
  return (
    <>
      <PageHeader title="Projects" subtitle="Everything we are working on for you." />
      <DataTable caption="Projects" columns={columns} rows={q.data} rowKey={(p) => p.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        onRowClick={(p) => navigate(`/portal/projects/${p.id}`)} empty={{ title: 'No projects yet.', message: 'Projects appear here once work starts.' }} />
    </>
  );
}

function Progress({ value }: { value: number }) {
  return (
    <div className="flex items-center gap-2" aria-label={`${value}% complete`}>
      <div className="h-2 w-24 overflow-hidden rounded-full bg-wash"><div className="h-full bg-ink" style={{ width: `${Math.min(100, Math.max(0, value))}%` }} /></div>
      <span className="text-[13px] tabular-nums">{value}%</span>
    </div>
  );
}

export function PortalProjectPage() {
  const { id = '' } = useParams();
  const { can } = useAuth();
  const q = useQuery({ queryKey: ['portal', 'projects', id], queryFn: () => api<ProjectView>(`/portal/projects/${id}`) });
  const send = useApiMutation((v: { body: string; done: () => void }) => api(`/portal/projects/${id}/messages`, { method: 'POST', body: { body: v.body } }),
    { success: 'Message sent to the team.', invalidate: [['portal']], onSuccess: (_r, v) => v.done() });
  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data; const p = d.project;
  return (
    <>
      <PageHeader title={p.name} subtitle={`${p.projectCode}${p.serviceName ? ` · ${p.serviceName}` : ''}`} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[2fr_1fr]">
        <Section title="Overview">
          <DetailList items={[['Status', <Status value={p.status} />], ['Progress', <Progress value={p.progressPercent} />], ['Project manager', p.projectManager],
            ['Start', formatDate(p.startDate)], ['Expected delivery', formatDate(p.expectedDeliveryDate)],
            ...(p.actualCompletionDate ? [['Completed', formatDate(p.actualCompletionDate)] as [string, string]] : [])]} />
          {d.description && <p className="mt-5 whitespace-pre-wrap text-[15px]">{d.description}</p>}
        </Section>
        <Section title="Milestones">
          {d.milestones.length === 0 ? <p className="text-[14px] text-steel">No milestones yet.</p> : (
            <ul className="divide-y divide-line">{d.milestones.map((m) => (
              <li key={m.id} className="flex items-center justify-between gap-2 py-2 text-[14px]"><div><p className="font-semibold">{m.title}</p><p className="text-[13px] text-steel">Due {formatDate(m.dueDate)}</p></div><Status value={m.status} /></li>))}</ul>)}
        </Section>
      </div>
      <div className="mt-6">
        <Tabs tabs={[
          { value: 'tasks', label: `Tasks (${d.tasks.length})`, content: d.tasks.length === 0 ? <p className="text-[14px] text-steel">No tasks shared with you yet.</p> : (
            <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Task</th><th className="pb-2">Status</th><th className="pb-2">Due</th></tr></thead>
              <tbody>{d.tasks.map((t) => <tr key={t.id} className="border-t border-line"><td className="py-2">{t.title}{t.milestoneTitle && <span className="block text-[13px] text-steel">{t.milestoneTitle}</span>}</td>
                <td className="py-2"><Status value={t.status} /></td><td className="py-2">{formatDate(t.dueDate)}</td></tr>)}</tbody></table>) },
          { value: 'deliverables', label: `Deliverables (${d.deliverables.length})`, content: d.deliverables.length === 0 ? <p className="text-[14px] text-steel">Approved deliverables will appear here.</p> : (
            <ul className="divide-y divide-line">{d.deliverables.map((x) => (
              <li key={x.id} className="flex flex-wrap items-center justify-between gap-2 py-2 text-[14px]"><span><span className="font-semibold">{x.title}</span> · v{x.versionNo} <span className="text-steel">· {x.fileName} · {fileSize(x.sizeBytes)} · {formatDate(x.approvedAt)}</span></span>
                <Button size="sm" variant="ghost" icon={<Download size={14} />} onClick={() => void download(`/portal/projects/${id}/files/${x.fileId}`)}>Download</Button></li>))}</ul>) },
          { value: 'documents', label: `Documents (${d.documents.length})`, content: <DocumentList docs={d.documents} path={(f) => `/portal/projects/${id}/files/${f}`} empty="No documents shared on this project yet." /> },
          { value: 'messages', label: `Messages (${d.messages.length})`, content: (
            <Notes label="Message the project team" submitLabel="Send message" canAdd={can(P.PORTAL_MESSAGE)} pending={send.isPending} onAdd={(body, done) => send.mutate({ body, done })}
              items={[...d.messages].reverse().map((m) => ({ id: m.id, body: m.body, createdAt: m.createdAt, author: m.fromClient ? `${m.author ?? 'You'} (you)` : `${m.author ?? 'MKH'} (MKH)` }))} />) },
          { value: 'history', label: 'Status history', content: (
            <ul className="flex flex-col gap-2 text-[14px]">{d.history.map((h, i) => <li key={i}><Status value={h.toStatus} /> <span className="text-steel">· {formatDateTime(h.changedAt)}</span></li>)}</ul>) },
        ]} />
      </div>
    </>
  );
}

function DocumentList({ docs, path, empty }: { docs: PortalDocument[]; path: (fileId: string) => string; empty: string }) {
  if (docs.length === 0) return <p className="text-[14px] text-steel">{empty}</p>;
  return (
    <ul className="divide-y divide-line">{docs.map((f) => (
      <li key={f.id} className="flex items-center justify-between gap-2 py-2 text-[14px]"><span>{f.fileName} <span className="text-steel">· {fileSize(f.sizeBytes)} · {formatDate(f.sharedAt)}</span></span>
        <Button size="sm" variant="ghost" icon={<Download size={14} />} onClick={() => void download(path(f.id))}>Download</Button></li>))}</ul>
  );
}

export function PortalDocumentsPage() {
  const q = useQuery({ queryKey: ['portal', 'documents'], queryFn: () => api<PortalDocument[]>('/portal/documents') });
  return (
    <>
      <PageHeader title="Documents" subtitle="Contracts and other documents we shared with you. Project files are on each project." />
      {q.error ? <ErrorState error={q.error} onRetry={() => void q.refetch()} /> : !q.data ? <Skeleton className="h-48" />
        : <Section title={`Shared documents (${q.data.length})`}><DocumentList docs={q.data} path={(f) => `/portal/documents/${f}`} empty="No documents shared yet." /></Section>}
    </>
  );
}

export function PortalInvoicesPage() {
  const navigate = useNavigate();
  const q = useQuery({ queryKey: ['portal', 'invoices'], queryFn: () => api<InvoiceCard[]>('/portal/invoices') });
  const columns: Column<InvoiceCard>[] = [
    { id: 'n', header: 'Invoice', cell: (i) => <div><Link className="font-semibold hover:underline" to={`/portal/invoices/${i.id}`}>{i.number}</Link>{i.projectName && <p className="text-[13px] text-steel">{i.projectName}</p>}</div> },
    { id: 's', header: 'Status', cell: (i) => <Status value={i.status} /> },
    { id: 'issued', header: 'Issued', cell: (i) => formatDate(i.issueDate) },
    { id: 'due', header: 'Due', cell: (i) => formatDate(i.dueDate) },
    { id: 'total', header: 'Total', align: 'right', cell: (i) => money(i.total, i.currency) },
    { id: 'bal', header: 'Balance due', align: 'right', cell: (i) => <span className="font-semibold">{money(i.balanceDue, i.currency)}</span> },
  ];
  return (
    <>
      <PageHeader title="Invoices" subtitle="Every invoice we issued to you, with what is still due." />
      <DataTable caption="Invoices" columns={columns} rows={q.data} rowKey={(i) => i.id} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        onRowClick={(i) => navigate(`/portal/invoices/${i.id}`)} empty={{ title: 'No invoices yet.', message: 'Issued invoices appear here.' }} />
    </>
  );
}

export function PortalInvoicePage() {
  const { id = '' } = useParams();
  const q = useQuery({ queryKey: ['portal', 'invoices', id], queryFn: () => api<InvoiceView>(`/portal/invoices/${id}`) });
  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-96" />;
  const d = q.data; const i = d.invoice; const m = (a: Amount) => money(a, i.currency);
  return (
    <>
      <PageHeader title={`Invoice ${i.number}`} subtitle={`Issued ${formatDate(i.issueDate)} · due ${formatDate(i.dueDate)}`}
        actions={<Button variant="primary" icon={<Download size={16} />} onClick={() => void download(`/portal/invoices/${id}/pdf`)}>Download PDF</Button>} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[2fr_1fr]">
        <Section title="Items">
          <table className="w-full text-[14px]"><thead><tr className="text-left text-[13px] text-steel"><th className="pb-2">Description</th><th className="pb-2 text-right">Qty</th><th className="pb-2 text-right">Price</th><th className="pb-2 text-right">Amount</th></tr></thead>
            <tbody>{d.lines.map((l) => <tr key={l.lineNo} className="border-t border-line"><td className="py-2">{l.description}</td><td className="py-2 text-right tabular-nums">{String(l.quantity)}</td>
              <td className="py-2 text-right tabular-nums">{m(l.unitPrice)}</td><td className="py-2 text-right tabular-nums">{m(l.lineTotal)}</td></tr>)}</tbody></table>
          {d.paymentInstructions && <div className="mt-5 rounded-[6px] bg-wash p-3"><p className="text-[13px] font-semibold text-steel">How to pay</p><p className="whitespace-pre-wrap text-[14px]">{d.paymentInstructions}</p></div>}
        </Section>
        <Section title="Summary">
          <DetailList columns={1} items={[['Status', <Status value={i.status} />], ['Subtotal', m(d.subtotal)], ['Discount', m(d.discountTotal)], ['Tax', m(d.taxTotal)],
            ['Total', <span className="font-semibold">{m(i.total)}</span>], ['Paid', m(i.amountPaid)], ['Credited', m(i.amountCredited)],
            ['Balance due', <span className="font-semibold">{m(i.balanceDue)}</span>],
            ...(d.periodStart ? [['Period', `${formatDate(d.periodStart)} – ${formatDate(d.periodEnd)}`] as [string, string]] : [])]} />
        </Section>
      </div>
      <div className="mt-6 grid grid-cols-1 gap-6 lg:grid-cols-2">
        <Section title={`Payments (${d.payments.length})`}><PaymentList payments={d.payments} /></Section>
        <Section title={`Credit notes (${d.creditNotes.length})`}>
          {d.creditNotes.length === 0 ? <p className="text-[14px] text-steel">None.</p> : (
            <ul className="divide-y divide-line">{d.creditNotes.map((c) => (
              <li key={c.id} className="flex items-center justify-between gap-2 py-2 text-[14px]"><span><span className="font-semibold">{c.number}</span> · {money(c.amount, c.currency)} <span className="text-steel">· {c.reason}</span></span>
                {c.hasPdf && <Button size="sm" variant="ghost" icon={<Download size={14} />} onClick={() => void download(`/portal/credit-notes/${c.id}/pdf`)}>PDF</Button>}</li>))}</ul>)}
        </Section>
      </div>
    </>
  );
}

function PaymentList({ payments }: { payments: PortalPayment[] }) {
  if (payments.length === 0) return <p className="text-[14px] text-steel">No payments recorded yet.</p>;
  return (
    <ul className="divide-y divide-line">{payments.map((p) => (
      <li key={p.id} className="flex flex-wrap items-center justify-between gap-2 py-2 text-[14px]">
        <span><span className="font-semibold">{money(p.amount, p.currency)}</span> · {formatDate(p.paymentDate)} <span className="text-steel">· {method(p.method)}{p.reference ? ` · ref ${p.reference}` : ''} · {p.invoiceNumber}</span></span>
        {p.hasProof && <Button size="sm" variant="ghost" icon={<Download size={14} />} onClick={() => void download(`/portal/payments/${p.id}/proof`)}>Proof</Button>}
      </li>))}</ul>
  );
}

export function PortalPaymentsPage() {
  const q = useQuery({ queryKey: ['portal', 'payments'], queryFn: () => api<PortalPayment[]>('/portal/payments') });
  return (
    <>
      <PageHeader title="Payments" subtitle="Payments we have received from you, with proof where one was attached." />
      {q.error ? <ErrorState error={q.error} onRetry={() => void q.refetch()} /> : !q.data ? <Skeleton className="h-48" />
        : q.data.length === 0 ? <EmptyState title="No payments yet." message="Payments appear here once we record them against an invoice." />
          : <Section title={`Payment history (${q.data.length})`}><PaymentList payments={q.data} /></Section>}
    </>
  );
}

export function PortalAccountPage() {
  const q = useQuery({ queryKey: ['portal', 'account'], queryFn: () => api<Account>('/portal/account') });
  if (q.error) return <ErrorState error={q.error} onRetry={() => void q.refetch()} />;
  if (!q.data) return <Skeleton className="h-64" />;
  const a = q.data; const c = a.client;
  return (
    <>
      <PageHeader title="Account" subtitle="Your sign-in and the company details we hold. To change company details, message your project manager."
        actions={<Link className="text-[14px] font-semibold underline" to="/account">Change name, phone or password</Link>} />
      <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
        <Section title="You">
          <DetailList columns={1} items={[['Name', a.fullName], ['Email', a.email], ['Phone', a.phone], ['Portal id', a.partnerCode],
            ['Last sign-in', a.lastLoginAt ? formatDateTime(a.lastLoginAt) : '—'], ['Account since', formatDate(a.memberSince)]]} />
        </Section>
        <Section title="Company">
          <DetailList columns={1} items={[['Company', c.company ?? c.name], ['Contact', c.name], ['Client code', c.clientCode], ['Email', c.email], ['Phone', c.phone],
            ['Address', [c.addressLine1, c.addressLine2, c.city, c.postalCode, c.country].filter(Boolean).join(', ') || null],
            ['Tax number', c.taxNumber ? `${c.taxLabel ?? 'Tax no.'} ${c.taxNumber}` : null], ['Billing currency', c.defaultCurrency]]} />
        </Section>
      </div>
    </>
  );
}
