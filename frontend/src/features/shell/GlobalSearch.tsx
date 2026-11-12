import { useQuery } from '@tanstack/react-query';
import { Search } from 'lucide-react';
import { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router';
import { humanize } from '@/components/ui/StatusBadge';
import { api } from '@/lib/api/client';

interface Hit { kind: string; id: string; title: string; subtitle: string | null; link: string }

/** Global search (SRCH-01). Results are already limited by the API to what the user may open. Ctrl/⌘+K focuses it. */
export function GlobalSearch() {
  const navigate = useNavigate();
  const [text, setText] = useState('');
  const [term, setTerm] = useState('');
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(0);
  const input = useRef<HTMLInputElement>(null);
  useEffect(() => { const t = setTimeout(() => setTerm(text.trim()), 250); return () => clearTimeout(t); }, [text]);
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => { if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') { e.preventDefault(); input.current?.focus(); } };
    window.addEventListener('keydown', onKey); return () => window.removeEventListener('keydown', onKey);
  }, []);
  const q = useQuery({ queryKey: ['search', term], queryFn: () => api<Hit[]>('/search', { query: { q: term } }), enabled: term.length >= 2, staleTime: 15_000 });
  const hits = q.data ?? [];
  const go = (h: Hit) => { setOpen(false); setText(''); navigate(h.link); };
  return (
    <div className="relative w-full max-w-md">
      <label className="relative block">
        <span className="sr-only">Search</span>
        <Search size={16} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-steel" aria-hidden="true" />
        <input ref={input} type="search" value={text} placeholder="Search clients, leads, projects, invoices…  (Ctrl K)" role="combobox" aria-expanded={open && term.length >= 2} aria-controls="global-search-results"
          onChange={(e) => { setText(e.target.value); setOpen(true); setActive(0); }} onFocus={() => setOpen(true)} onBlur={() => setTimeout(() => setOpen(false), 150)}
          onKeyDown={(e) => {
            if (e.key === 'ArrowDown') { e.preventDefault(); setActive((a) => Math.min(a + 1, hits.length - 1)); }
            if (e.key === 'ArrowUp') { e.preventDefault(); setActive((a) => Math.max(a - 1, 0)); }
            if (e.key === 'Enter' && hits[active]) { e.preventDefault(); go(hits[active]); }
            if (e.key === 'Escape') setOpen(false);
          }}
          className="h-10 w-full rounded-[6px] border border-line bg-paper pl-9 pr-3 text-[14px] focus:border-ink focus:outline-none" />
      </label>
      {open && term.length >= 2 && (
        <ul id="global-search-results" role="listbox" className="absolute left-0 right-0 top-11 z-50 max-h-[420px] overflow-y-auto rounded-[6px] border border-line bg-paper shadow-lg">
          {q.isFetching && hits.length === 0 && <li className="px-4 py-3 text-[14px] text-steel">Searching…</li>}
          {!q.isFetching && hits.length === 0 && <li className="px-4 py-3 text-[14px] text-steel">No results for “{term}”.</li>}
          {hits.map((h, i) => (
            <li key={`${h.kind}-${h.id}`} role="option" aria-selected={i === active}>
              <button type="button" onMouseDown={(e) => e.preventDefault()} onClick={() => go(h)} className={`block w-full px-4 py-2.5 text-left ${i === active ? 'bg-wash' : ''}`}>
                <span className="mr-2 text-[11px] font-bold uppercase tracking-wide text-steel">{humanize(h.kind)}</span>
                <span className="text-[14px] font-semibold">{h.title}</span>
                {h.subtitle && <p className="truncate text-[13px] text-steel">{h.subtitle}</p>}
              </button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
