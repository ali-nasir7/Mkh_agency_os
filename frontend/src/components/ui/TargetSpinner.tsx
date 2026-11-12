import { cn } from '@/lib/cn';

/** BB p.20: the target motif is the loading mark in digital products. */
export function TargetSpinner({ size = 32, label = 'Loading', className }: { size?: number; label?: string; className?: string }) {
  return (
    <span role={label ? 'status' : undefined} aria-label={label || undefined} className={cn('inline-flex', className)}>
      <svg width={size} height={size} viewBox="0 0 40 40" aria-hidden="true" className="animate-pulse">
        <circle cx="20" cy="20" r="18" fill="none" stroke="currentColor" strokeWidth="3" className="text-mkh-red" />
        <circle cx="20" cy="20" r="11" fill="none" stroke="currentColor" strokeWidth="3" className="text-mkh-red" />
        <circle cx="20" cy="20" r="4" className="fill-mkh-red" />
      </svg>
    </span>
  );
}
