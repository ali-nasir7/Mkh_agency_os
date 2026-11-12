import { useQuery } from '@tanstack/react-query';
import { api } from './client';
import type { Option } from '@/components/ui/Field';

/** Small option lists for selects. Each call is permission-checked by the API. */
export function useOptions(path: string, map: (row: Record<string, unknown>) => Option, enabled = true) {
  return useQuery({
    queryKey: ['options', path],
    queryFn: () => api<Record<string, unknown>[]>(path),
    select: (rows) => rows.map(map),
    staleTime: 60_000,
    enabled,
  });
}

export const asOption = (label: string) => (r: Record<string, unknown>): Option => ({ value: String(r.id), label: String(r[label] ?? '') });
