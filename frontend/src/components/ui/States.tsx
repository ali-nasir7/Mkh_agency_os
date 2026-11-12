import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';
import { userMessage, ApiError } from '@/lib/api/errors';
import { Button } from './Button';

export function EmptyState({ title, message, action }: { title: string; message: string; action?: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-3 rounded-[6px] border border-dashed border-line bg-paper px-6 py-14 text-center">
      <svg width="40" height="40" viewBox="0 0 40 40" aria-hidden="true">
        <circle cx="20" cy="20" r="18" fill="none" strokeWidth="2" className="stroke-line" />
        <circle cx="20" cy="20" r="11" fill="none" strokeWidth="2" className="stroke-line" />
        <circle cx="20" cy="20" r="4" className="fill-mkh-red" />
      </svg>
      <h3 className="text-[18px] font-extrabold">{title}</h3>
      <p className="max-w-md text-[15px] text-steel">{message}</p>
      {action}
    </div>
  );
}

export function ErrorState({ error, onRetry }: { error: unknown; onRetry?: () => void }) {
  const traceId = error instanceof ApiError ? error.traceId : undefined;
  return (
    <div role="alert" className="flex flex-col items-start gap-3 rounded-[6px] border border-mkh-red bg-paper px-5 py-4">
      <p className="font-semibold text-mkh-red">This could not be loaded.</p>
      <p className="text-[15px] text-ink">{userMessage(error)}</p>
      {traceId && <p className="text-[13px] text-steel">Reference: {traceId}</p>}
      {onRetry && <Button size="sm" onClick={onRetry}>Try again</Button>}
    </div>
  );
}

export function Skeleton({ className }: { className?: string }) {
  return <div aria-hidden="true" className={cn('animate-pulse rounded-[6px] bg-wash', className)} />;
}

export function TableSkeleton({ rows = 6, cols = 5 }: { rows?: number; cols?: number }) {
  return (
    <div role="status" aria-label="Loading" className="flex flex-col gap-2">
      {Array.from({ length: rows }, (_, r) => (
        <div key={r} className="grid gap-3" style={{ gridTemplateColumns: `repeat(${cols}, minmax(0,1fr))` }}>
          {Array.from({ length: cols }, (_, c) => <Skeleton key={c} className="h-9" />)}
        </div>
      ))}
    </div>
  );
}
