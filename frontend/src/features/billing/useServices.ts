import { useQuery } from '@tanstack/react-query';
import { api } from '@/lib/api/client';
import type { ServiceOption } from './LineItemsEditor';

interface ServiceDto { id: string; name: string; description: string | null; basePrice: number | string | null; currency: string | null; defaultTaxRate: number | string | null; active: boolean }

export function useServiceOptions() {
  return useQuery({
    queryKey: ['catalog', 'services', 'active'],
    queryFn: () => api<ServiceDto[]>('/catalog/services', { query: { activeOnly: true } }),
    select: (rows): ServiceOption[] => rows.map((s) => ({ value: s.id, label: s.name, basePrice: s.basePrice, currency: s.currency, taxRate: s.defaultTaxRate, description: s.description })),
    staleTime: 60_000,
  });
}
