import { AlertTriangle, CheckCircle2, Circle, CircleDot, Clock, MinusCircle, type LucideIcon } from 'lucide-react';
import { cn } from '@/lib/cn';

/**
 * Palette-only status badges (decision P-25): meaning comes from text + icon, never colour alone.
 *  positive  = Ink fill        attention = MKH Red outline   critical = MKH Red fill
 *  neutral   = Wash + Steel    progress  = Ink outline
 */
export type Tone = 'positive' | 'progress' | 'neutral' | 'attention' | 'critical' | 'muted';

const tones: Record<Tone, { cls: string; icon: LucideIcon }> = {
  positive: { cls: 'bg-ink text-paper border-ink', icon: CheckCircle2 },
  progress: { cls: 'bg-paper text-ink border-ink', icon: CircleDot },
  neutral: { cls: 'bg-wash text-ink border-line', icon: Circle },
  attention: { cls: 'bg-paper text-mkh-red border-mkh-red', icon: Clock },
  critical: { cls: 'bg-mkh-red text-paper border-mkh-red', icon: AlertTriangle },
  muted: { cls: 'bg-wash text-steel border-line', icon: MinusCircle },
};

export function StatusBadge({ label, tone }: { label: string; tone: Tone }) {
  const { cls, icon: Icon } = tones[tone];
  return (
    <span className={cn('inline-flex h-6 items-center gap-1.5 whitespace-nowrap rounded-[6px] border px-2 text-[13px] font-semibold', cls)}>
      <Icon size={13} strokeWidth={2.25} aria-hidden="true" />
      {label}
    </span>
  );
}

/** Status → tone maps used across modules, in one place so every screen agrees. */
export const STATUS_TONES: Record<string, Tone> = {
  // invoices
  DRAFT: 'neutral', ISSUED: 'progress', PARTIALLY_PAID: 'attention', PAID: 'positive', OVERDUE: 'critical', CANCELLED: 'muted',
  // leads
  NEW: 'neutral', CONTACTED: 'progress', QUALIFIED: 'progress', PROPOSAL_SENT: 'progress', NEGOTIATION: 'attention', WON: 'positive', LOST: 'muted',
  // projects
  PLANNING: 'neutral', ACTIVE: 'progress', ON_HOLD: 'attention', IN_REVIEW: 'attention', COMPLETED: 'positive',
  // tasks
  TODO: 'neutral', IN_PROGRESS: 'progress', DONE: 'positive', BLOCKED: 'critical',
  // generic
  INVITED: 'neutral', PENDING_VERIFICATION: 'attention', SUSPENDED: 'critical', DEACTIVATED: 'muted',
  PENDING: 'neutral', ELIGIBLE: 'progress', APPROVED: 'positive', REJECTED: 'muted', SUBMITTED: 'attention', VOID: 'muted',
  SENT: 'progress', ACCEPTED: 'positive', EXPIRED: 'muted', CONVERTED: 'positive', PAUSED: 'attention', ENDED: 'muted',
  DEAD: 'critical', RETRY_SCHEDULED: 'attention', CAPTURED: 'neutral', SENDING: 'progress',
};

export function humanize(status: string): string {
  const s = status.replace(/_/g, ' ').toLowerCase();
  return s.charAt(0).toUpperCase() + s.slice(1);
}

export function Status({ value }: { value: string }) {
  return <StatusBadge label={humanize(value)} tone={STATUS_TONES[value] ?? 'neutral'} />;
}
