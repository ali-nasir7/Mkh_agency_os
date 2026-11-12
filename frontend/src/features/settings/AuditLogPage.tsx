import { useQuery } from '@tanstack/react-query';
import { Download } from 'lucide-react';
import { useState } from 'react';
import { ListToolbar } from '@/components/common/ListToolbar';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { Drawer } from '@/components/ui/Dialog';
import { TextField } from '@/components/ui/Field';
import { PageHeader } from '@/components/ui/PageHeader';
import { humanize } from '@/components/ui/StatusBadge';
import { api, download, type Page } from '@/lib/api/client';
import { asOption, useOptions } from '@/lib/api/options';
import { formatDateTime } from '@/lib/format';
import { useListParams } from '@/lib/hooks/useListParams';

interface AuditEntry { id: number; occurredAt: string; actorId: string | null; actorName: string | null; actorProfile: string | null; action: string;
  entityType: string | null; entityId: string | null; requestId: string | null; before: string | null; after: string | null }

function pretty(json: string | null): string {
  if (!json) return '—';
  try { return JSON.stringify(JSON.parse(json), null, 2); } catch { return json; }
}

/** Read-only audit log (C-35). The log is append-only in the database; there is nothing to edit here. */
export function AuditLogPage() {
  const lp = useListParams();
  const [open, setOpen] = useState<AuditEntry | null>(null);
  const facets = useQuery({ queryKey: ['audit', 'facets'], queryFn: () => api<{ actions: string[]; entityTypes: string[] }>('/audit/facets'), staleTime: 60_000 });
  const users = useOptions('/employees/options', asOption('name'));
  const query = { ...lp.query };
  const q = useQuery({ queryKey: ['audit', query], queryFn: () => api<Page<AuditEntry>>('/audit', { query }), placeholderData: (p) => p });
  const columns: Column<AuditEntry>[] = [
    { id: 'at', header: 'When', cell: (e) => <span className="whitespace-nowrap">{formatDateTime(e.occurredAt)}</span> },
    { id: 'who', header: 'Who', cell: (e) => <div>{e.actorName ?? 'System'}{e.actorProfile && <p className="text-[12px] text-steel">{humanize(e.actorProfile)}</p>}</div> },
    { id: 'action', header: 'Action', cell: (e) => <span className="font-semibold">{humanize(e.action)}</span> },
    { id: 'entity', header: 'Record', cell: (e) => (e.entityType ? <span>{humanize(e.entityType)}<span className="block max-w-56 truncate text-[12px] text-steel">{e.entityId}</span></span> : '—') },
    { id: 'more', header: '', align: 'right', cell: (e) => <Button size="sm" variant="ghost" onClick={() => setOpen(e)}>Details</Button> },
  ];
  return (
    <>
      <PageHeader title="Audit log" subtitle="Every sensitive action, newest first. Entries cannot be changed or deleted."
        actions={<Button icon={<Download size={16} />} onClick={() => void download('/audit/export', lp.query)}>Export CSV</Button>} />
      <ListToolbar search={lp.get('q')} onSearch={(v) => lp.set({ q: v })} placeholder="Search action, person or record id"
        filters={[
          { label: 'Action', value: lp.get('action'), options: (facets.data?.actions ?? []).map((a) => ({ value: a, label: humanize(a) })), onChange: (v) => lp.set({ action: v }) },
          { label: 'Record type', value: lp.get('entityType'), options: (facets.data?.entityTypes ?? []).map((a) => ({ value: a, label: humanize(a) })), onChange: (v) => lp.set({ entityType: v }) },
          { label: 'Person', value: lp.get('actorId'), options: users.data ?? [], onChange: (v) => lp.set({ actorId: v }) },
        ]} />
      <div className="mb-4 grid max-w-md grid-cols-2 gap-3">
        <TextField label="From" type="date" value={lp.get('from')} onChange={(e) => lp.set({ from: e.target.value })} />
        <TextField label="To" type="date" value={lp.get('to')} onChange={(e) => lp.set({ to: e.target.value })} />
      </div>
      <DataTable caption="Audit log" columns={columns} rows={q.data?.items} rowKey={(e) => String(e.id)} loading={q.isFetching} error={q.error} onRetry={() => void q.refetch()}
        page={q.data && { ...q.data, onPageChange: lp.setPage }} empty={{ title: 'No entries match.', message: 'Change the filters or the date range.' }} />
      <Drawer open={!!open} onOpenChange={() => setOpen(null)} title={open ? humanize(open.action) : ''} description={open ? `${formatDateTime(open.occurredAt)} · ${open.actorName ?? 'System'}` : undefined}>
        {open && (
          <div className="flex flex-col gap-4 text-[14px]">
            <p><span className="font-semibold">Record:</span> {open.entityType ? `${humanize(open.entityType)} ${open.entityId ?? ''}` : '—'}</p>
            {open.requestId && <p><span className="font-semibold">Request id:</span> {open.requestId}</p>}
            <div><p className="font-semibold">Before</p><pre className="mt-1 overflow-x-auto rounded-[6px] bg-wash p-3 text-[12px]">{pretty(open.before)}</pre></div>
            <div><p className="font-semibold">After</p><pre className="mt-1 overflow-x-auto rounded-[6px] bg-wash p-3 text-[12px]">{pretty(open.after)}</pre></div>
          </div>
        )}
      </Drawer>
    </>
  );
}
