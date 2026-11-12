import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { DataTable } from '@/components/ui/DataTable';
import { Drawer, Modal } from '@/components/ui/Dialog';
import { TextField } from '@/components/ui/Field';
import { KpiTile, Section } from '@/components/ui/PageHeader';
import { Status, humanize } from '@/components/ui/StatusBadge';
import { api, type Page } from '@/lib/api/client';
import { formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';

interface Row { id: string; templateKey: string; to: string; subject: string; status: string; attemptCount: number; maxAttempts: number; nextAttemptAt: string | null; sentAt: string | null; lastError: string | null; createdAt: string }
interface Detail { delivery: Row; bodyHtml: string | null; bodyText: string | null; redacted: boolean;
  attempts: { attemptNo: number; startedAt: string; finishedAt: string | null; outcome: string; smtpReplyCode: number | null; errorClass: string | null; errorMessage: string | null }[] }

/** Outbox monitor (MP §6.N): every email with its attempts; retry dead ones; send a test. */
export function EmailDeliveriesPanel() {
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const [open, setOpen] = useState<string | null>(null);
  const [test, setTest] = useState<string | null>(null);
  const summary = useQuery({ queryKey: ['email', 'summary'], queryFn: () => api<{ pending: number; failedRetrying: number; dead: number; mailEnabled: boolean }>('/email-deliveries/summary') });
  const q = useQuery({ queryKey: ['email', status, page], queryFn: () => api<Page<Row>>('/email-deliveries', { query: { status: status || undefined, page } }), placeholderData: (p) => p });
  const detail = useQuery({ queryKey: ['email', 'detail', open], queryFn: () => api<Detail>(`/email-deliveries/${open}`), enabled: !!open });
  const inv = [['email']];
  const retry = useApiMutation((id: string) => api(`/email-deliveries/${id}/retry`, { method: 'POST' }), { success: 'Queued for another attempt.', invalidate: inv });
  const cancel = useApiMutation((id: string) => api(`/email-deliveries/${id}/cancel`, { method: 'POST' }), { success: 'Delivery cancelled.', invalidate: inv });
  const sendTest = useApiMutation(() => api('/email-deliveries/test', { method: 'POST', body: { to: test } }), { success: 'Test email queued.', invalidate: inv, onSuccess: () => setTest(null) });
  const s = summary.data;
  return (
    <div className="flex flex-col gap-6">
      {s && <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
        <KpiTile label="Mail sending" value={s.mailEnabled ? 'On' : 'Off'} summary={s.mailEnabled ? 'SMTP configured' : 'Emails are captured here, not sent'} />
        <KpiTile label="Waiting" value={String(s.pending)} /><KpiTile label="Retrying" value={String(s.failedRetrying)} /><KpiTile label="Failed" value={String(s.dead)} summary="After all attempts" />
      </div>}
      <Section title="Deliveries" actions={<Button size="sm" onClick={() => setTest('')}>Send test email</Button>}>
        <div className="mb-3 flex flex-wrap gap-2">{['', 'PENDING', 'SENDING', 'RETRY_SCHEDULED', 'SENT', 'CAPTURED', 'DEAD', 'CANCELLED'].map((x) => (
          <Button key={x} size="sm" variant={status === x ? 'primary' : 'secondary'} onClick={() => { setStatus(x); setPage(0); }}>{x ? humanize(x) : 'All'}</Button>))}</div>
        <DataTable caption="Email deliveries" rows={q.data?.items} rowKey={(r) => r.id} loading={q.isFetching} error={q.error} onRowClick={(r) => setOpen(r.id)}
          page={q.data && { ...q.data, onPageChange: setPage }} empty={{ title: 'No emails here.', message: 'Every email the system sends is listed with its attempts.' }}
          columns={[
            { id: 'sub', header: 'Email', cell: (r) => <div><p className="font-semibold">{r.subject}</p><p className="text-[13px] text-steel">{r.to} · {humanize(r.templateKey)}</p></div> },
            { id: 's', header: 'Status', cell: (r) => <Status value={r.status} /> },
            { id: 'a', header: 'Attempts', cell: (r) => `${r.attemptCount}/${r.maxAttempts}` },
            { id: 't', header: 'When', cell: (r) => formatDateTime(r.sentAt ?? r.nextAttemptAt ?? r.createdAt) },
            { id: 'x', header: '', align: 'right', cell: (r) => <span onClick={(e) => e.stopPropagation()} className="flex justify-end gap-1">
              {(r.status === 'DEAD' || r.status === 'RETRY_SCHEDULED') && <Button size="sm" onClick={() => retry.mutate(r.id)}>Retry now</Button>}
              {(r.status === 'PENDING' || r.status === 'RETRY_SCHEDULED') && <Button size="sm" variant="ghost" onClick={() => cancel.mutate(r.id)}>Cancel</Button>}</span> },
          ]} />
      </Section>
      <Drawer open={open !== null} onOpenChange={() => setOpen(null)} title={detail.data?.delivery.subject ?? 'Email'}>
        {detail.data && <div className="flex flex-col gap-4 text-[14px]">
          <p>To {detail.data.delivery.to} · <Status value={detail.data.delivery.status} /></p>
          {detail.data.redacted ? <p className="rounded-[6px] bg-wash p-3 text-steel">The body contained a sign-in or setup link and was removed after sending.</p>
            : <pre className="max-h-80 overflow-auto whitespace-pre-wrap rounded-[6px] bg-wash p-3 text-[13px]">{detail.data.bodyText}</pre>}
          <div><p className="mb-2 font-semibold">Attempts</p>{detail.data.attempts.length === 0 ? <p className="text-steel">Not attempted yet.</p> : (
            <ul className="flex flex-col gap-2">{detail.data.attempts.map((a) => <li key={a.attemptNo}>#{a.attemptNo} · {humanize(a.outcome)} · {formatDateTime(a.startedAt)}{a.smtpReplyCode ? ` · SMTP ${a.smtpReplyCode}` : ''}{a.errorMessage ? <p className="text-mkh-red">{a.errorMessage}</p> : null}</li>)}</ul>)}</div>
        </div>}
      </Drawer>
      <Modal open={test !== null} onOpenChange={() => setTest(null)} title="Send a test email" footer={<><Button onClick={() => setTest(null)}>Cancel</Button><Button variant="primary" disabled={!test} loading={sendTest.isPending} onClick={() => sendTest.mutate(undefined)}>Send</Button></>}>
        <TextField label="Send to" type="email" value={test ?? ''} onChange={(e) => setTest(e.target.value)} />
      </Modal>
    </div>
  );
}
