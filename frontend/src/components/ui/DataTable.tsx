import { ArrowDown, ArrowUp, ArrowUpDown } from 'lucide-react';
import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';
import { Pagination } from './Pagination';
import { EmptyState, ErrorState, TableSkeleton } from './States';

export interface Column<T> {
  id: string;
  header: string;
  cell: (row: T) => ReactNode;
  /** Server field name when the column is sortable (whitelisted by the API). */
  sortField?: string;
  align?: 'left' | 'right';
  className?: string;
}

export interface SortState { field: string; direction: 'asc' | 'desc' }

interface Props<T> {
  columns: Column<T>[];
  rows: T[] | undefined;
  rowKey: (row: T) => string;
  loading?: boolean;
  error?: unknown;
  onRetry?: () => void;
  sort?: SortState;
  onSortChange?: (sort: SortState) => void;
  page?: { page: number; size: number; totalItems: number; totalPages: number; onPageChange: (p: number) => void };
  empty: { title: string; message: string; action?: ReactNode };
  onRowClick?: (row: T) => void;
  caption: string;
}

/** Server-driven table: sorting and paging are requests, never client-side slicing (MP §7). */
export function DataTable<T>({ columns, rows, rowKey, loading, error, onRetry, sort, onSortChange, page, empty, onRowClick, caption }: Props<T>) {
  if (error) return <ErrorState error={error} onRetry={onRetry} />;
  if (loading && !rows) return <TableSkeleton cols={Math.min(columns.length, 6)} />;
  if (!rows || rows.length === 0) return <EmptyState {...empty} />;

  const toggle = (field: string) => {
    if (!onSortChange) return;
    const direction = sort?.field === field && sort.direction === 'asc' ? 'desc' : 'asc';
    onSortChange({ field, direction });
  };

  return (
    <div className="overflow-hidden rounded-[6px] border border-line bg-paper">
      <div className="overflow-x-auto">
        <table className="w-full border-collapse text-left text-[14px]">
          <caption className="sr-only">{caption}</caption>
          <thead className="bg-wash">
            <tr>
              {columns.map((c) => {
                const active = sort?.field === c.sortField;
                const ariaSort = active ? (sort?.direction === 'asc' ? 'ascending' : 'descending') : undefined;
                return (
                  <th key={c.id} scope="col" aria-sort={ariaSort}
                    className={cn('whitespace-nowrap border-b border-line px-4 py-2.5 text-[13px] font-semibold text-steel', c.align === 'right' && 'text-right', c.className)}>
                    {c.sortField && onSortChange ? (
                      <button type="button" onClick={() => toggle(c.sortField!)} className="inline-flex items-center gap-1 hover:text-ink">
                        {c.header}
                        {active ? (sort?.direction === 'asc' ? <ArrowUp size={13} /> : <ArrowDown size={13} />) : <ArrowUpDown size={13} className="opacity-50" />}
                      </button>
                    ) : c.header}
                  </th>
                );
              })}
            </tr>
          </thead>
          <tbody className={cn(loading && 'opacity-60')}>
            {rows.map((row) => (
              <tr key={rowKey(row)} onClick={onRowClick ? () => onRowClick(row) : undefined}
                className={cn('border-b border-line last:border-b-0', onRowClick && 'cursor-pointer hover:bg-wash')}>
                {columns.map((c) => (
                  <td key={c.id} className={cn('px-4 py-3 align-middle', c.align === 'right' && 'text-right tabular-nums', c.className)}>{c.cell(row)}</td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {page && <Pagination {...page} />}
    </div>
  );
}
