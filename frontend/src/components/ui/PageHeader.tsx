import type { ReactNode } from 'react';

/** Anton capitals page title with the 64 px red rule (BB p.16, p.20). */
export function PageHeader({ title, subtitle, actions }: { title: string; subtitle?: string; actions?: ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-end justify-between gap-4">
      <div>
        <h1 className="font-display text-[32px] leading-[1.05] md:text-[40px]">{title}</h1>
        <div className="red-rule mt-3" />
        {subtitle && <p className="mt-3 max-w-2xl text-[15px] text-steel">{subtitle}</p>}
      </div>
      {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
    </div>
  );
}

export function Section({ title, children, actions }: { title: string; children: ReactNode; actions?: ReactNode }) {
  return (
    <section className="rounded-[6px] border border-line bg-paper">
      <header className="flex items-center justify-between gap-3 border-b border-line px-5 py-3">
        <h2 className="text-[16px] font-extrabold">{title}</h2>
        {actions}
      </header>
      <div className="p-5">{children}</div>
    </section>
  );
}

/** Big number in Anton (BB p.26). `summary` is the plain-text reading of the number. */
export function KpiTile({ label, value, summary }: { label: string; value: string; summary?: string }) {
  return (
    <div className="flex flex-col gap-2 rounded-[6px] border border-line bg-paper p-5">
      <span className="text-[13px] font-semibold text-steel">{label}</span>
      <span className="font-display text-[32px] leading-none">{value}</span>
      {summary && <span className="text-[13px] text-steel">{summary}</span>}
    </div>
  );
}
