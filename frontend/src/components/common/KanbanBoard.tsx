import { useState, type ReactNode } from 'react';
import { humanize } from '@/components/ui/StatusBadge';
import { cn } from '@/lib/cn';

export interface KanbanColumn<T> { status: string; total: number; items: T[] }

/**
 * Status board shared by leads and tasks (C-35). Cards move by drag and drop, or with the "Move to" menu on each card
 * for keyboard and touch users. The board never changes state itself: `onMove` calls the same status endpoint as the
 * detail page, so the server applies every rule (permissions, required reasons, optimistic versions) and the board
 * refreshes from the answer.
 */
export function KanbanBoard<T>({ columns, cardKey, renderCard, canMove, onMove, label, columnLabel = humanize }: {
  columns: KanbanColumn<T>[]; cardKey: (item: T) => string; renderCard: (item: T) => ReactNode;
  canMove?: (item: T) => boolean; onMove: (item: T, toStatus: string) => void; label: string; columnLabel?: (status: string) => string;
}) {
  const [dragging, setDragging] = useState<{ item: T; from: string } | null>(null);
  const [over, setOver] = useState<string | null>(null);
  const statuses = columns.map((c) => c.status);

  return (
    <div role="region" aria-label={label} className="flex gap-4 overflow-x-auto pb-4">
      {columns.map((col) => (
        <section key={col.status} aria-label={`${columnLabel(col.status)}: ${col.total}`}
          className={cn('flex w-72 shrink-0 flex-col rounded-[8px] border border-line bg-wash', over === col.status && 'border-ink')}
          onDragOver={(e) => { if (dragging && dragging.from !== col.status) { e.preventDefault(); setOver(col.status); } }}
          onDragLeave={() => setOver((o) => (o === col.status ? null : o))}
          onDrop={(e) => { e.preventDefault(); setOver(null); if (dragging && dragging.from !== col.status) onMove(dragging.item, col.status); setDragging(null); }}>
          <header className="flex items-center justify-between border-b border-line px-3 py-2">
            <h2 className="text-[13px] font-semibold uppercase tracking-wide text-ink">{columnLabel(col.status)}</h2>
            <span className="text-[13px] text-steel">{col.total}</span>
          </header>
          <ul className="flex min-h-24 flex-col gap-2 p-2">
            {col.items.map((item) => {
              const movable = canMove ? canMove(item) : true;
              return (
                <li key={cardKey(item)} draggable={movable} onDragStart={() => setDragging({ item, from: col.status })} onDragEnd={() => { setDragging(null); setOver(null); }}
                  className={cn('rounded-[6px] border border-line bg-paper p-3 text-[14px] shadow-sm', movable && 'cursor-grab active:cursor-grabbing')}>
                  {renderCard(item)}
                  {movable && (
                    <label className="mt-2 flex items-center gap-2 text-[12px] text-steel">
                      <span>Move to</span>
                      <select className="rounded-[4px] border border-line bg-paper px-1 py-0.5 text-[12px] text-ink" value=""
                        onChange={(e) => { if (e.target.value) onMove(item, e.target.value); }}>
                        <option value="">—</option>
                        {statuses.filter((s) => s !== col.status).map((s) => <option key={s} value={s}>{columnLabel(s)}</option>)}
                      </select>
                    </label>
                  )}
                </li>
              );
            })}
            {col.items.length === 0 && <li className="px-1 py-4 text-center text-[13px] text-steel">Nothing here.</li>}
            {col.total > col.items.length && <li className="px-1 text-[12px] text-steel">Showing {col.items.length} of {col.total}. Use the list to see all.</li>}
          </ul>
        </section>
      ))}
    </div>
  );
}
