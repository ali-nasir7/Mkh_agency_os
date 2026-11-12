import { useCallback, useMemo } from 'react';
import { useSearchParams } from 'react-router';
import type { SortState } from '@/components/ui/DataTable';

/**
 * List state (search, filters, sort, page) lives in the URL so lists can be bookmarked and
 * Back works (MP §7). Changing any filter returns to the first page.
 */
export function useListParams(defaultSort?: SortState) {
  const [params, setParams] = useSearchParams();

  const get = useCallback((key: string) => params.get(key) ?? '', [params]);
  const set = useCallback((updates: Record<string, string | null>) => {
    setParams((prev) => {
      const next = new URLSearchParams(prev);
      for (const [k, v] of Object.entries(updates)) {
        if (v === null || v === '') next.delete(k);
        else next.set(k, v);
      }
      if (!('page' in updates)) next.delete('page');
      return next;
    }, { replace: true });
  }, [setParams]);

  const sort = useMemo<SortState | undefined>(() => {
    const raw = params.get('sort');
    if (!raw) return defaultSort;
    const [field = '', direction] = raw.split(',');
    return { field, direction: direction === 'desc' ? 'desc' : 'asc' };
  }, [params, defaultSort]);

  const page = Number(params.get('page') ?? '0') || 0;

  /** Everything the API list endpoint needs as query parameters. */
  const query = useMemo(() => {
    const q: Record<string, string> = {};
    params.forEach((v, k) => { q[k] = v; });
    if (sort) q.sort = `${sort.field},${sort.direction}`;
    q.page = String(page);
    return q;
  }, [params, sort, page]);

  return {
    get, set, sort, page, query,
    setSort: (s: SortState) => set({ sort: `${s.field},${s.direction}` }),
    setPage: (p: number) => set({ page: String(p) }),
  };
}
