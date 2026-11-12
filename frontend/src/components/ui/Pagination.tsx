import { ChevronLeft, ChevronRight } from 'lucide-react';
import { formatNumber } from '@/lib/format';
import { Button } from './Button';

interface Props { page: number; size: number; totalItems: number; totalPages: number; onPageChange: (page: number) => void }

/** Zero-based server pages (docs/01 §4). */
export function Pagination({ page, size, totalItems, totalPages, onPageChange }: Props) {
  if (totalItems === 0) return null;
  const from = page * size + 1;
  const to = Math.min(totalItems, (page + 1) * size);
  return (
    <nav aria-label="Pagination" className="flex items-center justify-between gap-3 border-t border-line px-4 py-3 text-[13px] text-steel">
      <span>{formatNumber(from)}–{formatNumber(to)} of {formatNumber(totalItems)}</span>
      <div className="flex items-center gap-2">
        <Button size="sm" variant="ghost" disabled={page === 0} onClick={() => onPageChange(page - 1)} aria-label="Previous page"><ChevronLeft size={16} /></Button>
        <span className="text-ink">Page {page + 1} of {Math.max(totalPages, 1)}</span>
        <Button size="sm" variant="ghost" disabled={page + 1 >= totalPages} onClick={() => onPageChange(page + 1)} aria-label="Next page"><ChevronRight size={16} /></Button>
      </div>
    </nav>
  );
}
