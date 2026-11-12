import { useState } from 'react';
import { Button } from '@/components/ui/Button';
import { TextAreaField } from '@/components/ui/Field';
import { formatDateTime } from '@/lib/format';

/** Notes/comments thread with an add box. Text is shown as plain text (never HTML). */
export function Notes({ items, onAdd, pending, label = 'Add a note', canAdd = true, submitLabel = 'Save' }: {
  items: { id: string; author: string | null; body: string; createdAt: string }[];
  onAdd: (body: string, done: () => void) => void; pending?: boolean; label?: string; canAdd?: boolean; submitLabel?: string;
}) {
  const [body, setBody] = useState('');
  return (
    <div className="flex flex-col gap-4">
      {canAdd && (
        <form className="flex flex-col gap-2" onSubmit={(e) => { e.preventDefault(); if (body.trim()) onAdd(body.trim(), () => setBody('')); }}>
          <TextAreaField label={label} rows={3} value={body} maxLength={10000} onChange={(e) => setBody(e.target.value)} />
          <div><Button type="submit" size="sm" loading={pending} disabled={!body.trim()}>{submitLabel}</Button></div>
        </form>
      )}
      {items.length === 0 ? <p className="text-[14px] text-steel">No notes yet.</p> : (
        <ul className="flex flex-col gap-3">
          {items.map((n) => (
            <li key={n.id} className="rounded-[6px] border border-line p-3">
              <p className="whitespace-pre-wrap text-[14px]">{n.body}</p>
              <p className="mt-2 text-[13px] text-steel">{n.author ?? 'Someone'} · {formatDateTime(n.createdAt)}</p>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
