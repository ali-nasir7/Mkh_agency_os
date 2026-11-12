import type { ReactNode } from 'react';

/** Signature line used verbatim (BB p.3). */
export function AuthLayout({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div className="grid min-h-screen bg-paper lg:grid-cols-[minmax(0,5fr)_minmax(0,6fr)]">
      <div className="relative hidden flex-col justify-between overflow-hidden bg-ink p-12 text-paper lg:flex">
        <img src="/brand/LOGO-MKH-WHITE.png" alt="MKH Digital Solution" className="w-[180px]" />
        <svg aria-hidden="true" className="absolute -right-40 top-1/4 h-[520px] w-[520px]" viewBox="0 0 100 100">
          <circle cx="50" cy="50" r="48" fill="none" strokeWidth="1.2" className="stroke-mkh-red" opacity="0.7" />
          <circle cx="50" cy="50" r="34" fill="none" strokeWidth="1.2" className="stroke-mkh-red" opacity="0.45" />
          <circle cx="50" cy="50" r="20" fill="none" strokeWidth="1.2" className="stroke-mkh-red" opacity="0.3" />
        </svg>
        <div>
          <p className="font-display text-[44px] leading-[1.05]">More leads. More sales.<br /><span className="text-mkh-red">More growth.</span></p>
          <p className="mt-6 text-[13px] text-paper/60">MKH Digital Solution Private Limited · Karachi, working worldwide</p>
        </div>
      </div>
      <div className="flex items-center justify-center px-6 py-12">
        <div className="w-full max-w-[400px]">
          <img src="/brand/LOGO-MKH-BLACK.png" alt="MKH Digital Solution" className="mb-10 w-[150px] lg:hidden" />
          <h1 className="font-display text-[36px] leading-none">{title}</h1>
          <div className="red-rule mb-8 mt-3" />
          {children}
        </div>
      </div>
    </div>
  );
}
