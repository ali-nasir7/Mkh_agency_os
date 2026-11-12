import { useState } from 'react';
import { useNavigate } from 'react-router';
import { Button } from '@/components/ui/Button';
import { KpiTile, PageHeader, Section } from '@/components/ui/PageHeader';
import { Status } from '@/components/ui/StatusBadge';
import { api } from '@/lib/api/client';
import { useApiMutation } from '@/lib/hooks/useApiMutation';

interface Preview {
  batchId: string; status: string; totalRows: number; validRows: number; duplicateRows: number; errorRows: number; columns: string[];
  rows: { rowNumber: number; values: Record<string, string>; outcome: string; messages: string[] }[];
}

/** CSV import: upload → validation preview (errors and duplicates per row) → commit or discard (MP §6.D). */
export function LeadImportPage() {
  const navigate = useNavigate();
  const [file, setFile] = useState<File | null>(null);
  const [preview, setPreview] = useState<Preview | null>(null);
  const [includeDuplicates, setIncludeDuplicates] = useState(false);

  const upload = useApiMutation(() => { const fd = new FormData(); fd.append('file', file!); return api<Preview>('/leads/import', { method: 'POST', body: fd }); },
    { onSuccess: (p) => setPreview(p) });
  const commit = useApiMutation(() => api<Preview>(`/leads/import/${preview!.batchId}/commit`, { method: 'POST', query: { includeDuplicates } }),
    { success: 'Leads imported.', invalidate: [['leads']], onSuccess: (p) => setPreview(p) });
  const discard = useApiMutation(() => api(`/leads/import/${preview!.batchId}/discard`, { method: 'POST' }), { success: 'Import discarded.', onSuccess: () => { setPreview(null); setFile(null); } });

  return (
    <>
      <PageHeader title="Import leads" subtitle="Upload a CSV with a header row. Columns: name (required), company, email, phone, country, industry, service, budget, currency, source, priority, notes." />
      {!preview ? (
        <Section title="1. Choose the file">
          <div className="flex flex-col gap-4">
            <input type="file" accept=".csv,text/csv" aria-label="CSV file" onChange={(e) => setFile(e.target.files?.[0] ?? null)}
              className="text-[14px] file:mr-3 file:h-10 file:rounded-[6px] file:border file:border-line file:bg-paper file:px-4 file:font-semibold" />
            <p className="text-[13px] text-steel">Up to 5,000 rows. Nothing is saved until you confirm the preview.</p>
            <div><Button variant="primary" disabled={!file} loading={upload.isPending} onClick={() => upload.mutate(undefined)}>Check the file</Button></div>
          </div>
        </Section>
      ) : (
        <div className="flex flex-col gap-6">
          <div className="grid grid-cols-2 gap-4 lg:grid-cols-4">
            <KpiTile label="Rows" value={String(preview.totalRows)} />
            <KpiTile label="Ready" value={String(preview.validRows)} />
            <KpiTile label="Possible duplicates" value={String(preview.duplicateRows)} />
            <KpiTile label="With errors" value={String(preview.errorRows)} summary="These rows are skipped" />
          </div>
          <Section title="2. Review" actions={<Status value={preview.status} />}>
            <div className="max-h-[480px] overflow-auto">
              <table className="w-full text-[13px]">
                <thead className="sticky top-0 bg-wash"><tr><th className="p-2 text-left">Row</th><th className="p-2 text-left">Name</th><th className="p-2 text-left">Company</th><th className="p-2 text-left">Email</th><th className="p-2 text-left">Result</th><th className="p-2 text-left">Messages</th></tr></thead>
                <tbody>{preview.rows.map((r) => (
                  <tr key={r.rowNumber} className="border-t border-line align-top">
                    <td className="p-2">{r.rowNumber}</td><td className="p-2">{r.values.name}</td><td className="p-2">{r.values.company}</td><td className="p-2">{r.values.email}</td>
                    <td className="p-2"><Status value={r.outcome} /></td><td className="p-2">{r.messages.join(' ')}</td>
                  </tr>))}</tbody>
              </table>
            </div>
          </Section>
          {preview.status === 'VALIDATED' ? (
            <Section title="3. Confirm">
              <label className="mb-4 flex items-center gap-2 text-[14px]"><input type="checkbox" checked={includeDuplicates} onChange={(e) => setIncludeDuplicates(e.target.checked)} /> Also import rows marked as possible duplicates</label>
              <div className="flex gap-2">
                <Button onClick={() => discard.mutate(undefined)} loading={discard.isPending}>Discard</Button>
                <Button variant="primary" onClick={() => commit.mutate(undefined)} loading={commit.isPending} disabled={preview.validRows + (includeDuplicates ? preview.duplicateRows : 0) === 0}>
                  Import {preview.validRows + (includeDuplicates ? preview.duplicateRows : 0)} lead(s)
                </Button>
              </div>
            </Section>
          ) : <div><Button variant="primary" onClick={() => navigate('/leads')}>Back to leads</Button></div>}
        </div>
      )}
    </>
  );
}
