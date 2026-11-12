import { formatDateTime } from '@/lib/format';
import { humanize } from '@/components/ui/StatusBadge';

export interface TimelineEntry { at: string; who?: string | null; text: string; note?: string | null }

export function Timeline({ entries, empty = 'Nothing recorded yet.' }: { entries: TimelineEntry[]; empty?: string }) {
  if (entries.length === 0) return <p className="text-[14px] text-steel">{empty}</p>;
  return (
    <ol className="flex flex-col gap-3 border-l border-line pl-4">
      {entries.map((e, i) => (
        <li key={i} className="relative">
          <span className="absolute -left-[21px] top-1.5 h-2.5 w-2.5 rounded-full bg-ink" aria-hidden="true" />
          <p className="text-[14px]"><span className="font-semibold">{e.text}</span>{e.who ? <span className="text-steel"> · {e.who}</span> : null}</p>
          <p className="text-[13px] text-steel">{formatDateTime(e.at)}</p>
          {e.note && <p className="mt-1 text-[14px]">{e.note}</p>}
        </li>
      ))}
    </ol>
  );
}

export function statusChange(from: string | null | undefined, to: string): string {
  return from ? `${humanize(from)} → ${humanize(to)}` : humanize(to);
}
