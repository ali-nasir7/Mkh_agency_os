import { Search } from 'lucide-react';
import { useEffect, useState, type ReactNode } from 'react';
import type { Option } from '@/components/ui/Field';

/** Search box (debounced) and compact filter selects above a list. */
export function ListToolbar({ search, onSearch, placeholder = 'Search', filters, actions }: {
  search: string; onSearch: (q: string) => void; placeholder?: string;
  filters?: { label: string; value: string; options: Option[]; onChange: (v: string) => void }[];
  actions?: ReactNode;
}) {
  const [text, setText] = useState(search);
  const [prev, setPrev] = useState(search);
  if (prev !== search) { setPrev(search); setText(search); } // URL changed elsewhere (Back, a link)
  useEffect(() => {
    if (text === search) return;
    const t = setTimeout(() => onSearch(text.trim()), 350);
    return () => clearTimeout(t);
  }, [text, search, onSearch]);

  return (
    <div className="mb-4 flex flex-wrap items-center gap-2">
      <label className="relative min-w-[220px] flex-1 md:max-w-sm">
        <span className="sr-only">{placeholder}</span>
        <Search size={16} className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-steel" aria-hidden="true" />
        <input type="search" value={text} onChange={(e) => setText(e.target.value)} placeholder={placeholder}
          className="h-10 w-full rounded-[6px] border border-line bg-paper pl-9 pr-3 text-[15px] focus:border-ink focus:outline-none" />
      </label>
      {filters?.map((f) => (
        <label key={f.label} className="flex items-center">
          <span className="sr-only">{f.label}</span>
          <select value={f.value} onChange={(e) => f.onChange(e.target.value)}
            className="h-10 rounded-[6px] border border-line bg-paper px-3 text-[14px] focus:border-ink focus:outline-none">
            <option value="">{f.label}: all</option>
            {f.options.map((o) => <option key={o.value} value={o.value}>{o.label}</option>)}
          </select>
        </label>
      ))}
      {actions && <div className="ml-auto flex gap-2">{actions}</div>}
    </div>
  );
}
