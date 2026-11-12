import * as Popover from '@radix-ui/react-popover';
import { useQuery } from '@tanstack/react-query';
import { Bell } from 'lucide-react';
import { useNavigate } from 'react-router';
import { api } from '@/lib/api/client';
import { formatDateTime } from '@/lib/format';
import { useApiMutation } from '@/lib/hooks/useApiMutation';

interface Inbox { items: { id: string; type: string; title: string; body: string | null; linkPath: string | null; readAt: string | null; createdAt: string }[]; unread: number }

/** In-app notifications, refreshed every minute while the app is open. */
export function NotificationBell() {
  const navigate = useNavigate();
  const q = useQuery({ queryKey: ['notifications'], queryFn: () => api<Inbox>('/me/notifications'), refetchInterval: 60_000 });
  const read = useApiMutation((id: string) => api(`/me/notifications/${id}/read`, { method: 'POST' }), { invalidate: [['notifications']], silentError: true });
  const readAll = useApiMutation(() => api('/me/notifications/read-all', { method: 'POST' }), { invalidate: [['notifications']] });
  const unread = q.data?.unread ?? 0;
  return (
    <Popover.Root>
      <Popover.Trigger aria-label={unread ? `Notifications, ${unread} unread` : 'Notifications'} className="relative rounded-[6px] p-2 hover:bg-wash">
        <Bell size={20} />
        {unread > 0 && <span className="absolute right-1 top-1 min-w-[18px] rounded-full bg-mkh-red px-1 text-center text-[11px] font-bold leading-[18px] text-paper">{unread > 99 ? '99+' : unread}</span>}
      </Popover.Trigger>
      <Popover.Portal>
        <Popover.Content align="end" sideOffset={6} className="z-50 w-[360px] max-w-[calc(100vw-24px)] rounded-[6px] border border-line bg-paper shadow-lg">
          <div className="flex items-center justify-between border-b border-line px-4 py-2.5">
            <p className="text-[14px] font-extrabold">Notifications</p>
            {unread > 0 && <button type="button" className="text-[13px] font-semibold text-steel hover:text-ink" onClick={() => readAll.mutate(undefined)}>Mark all read</button>}
          </div>
          <ul className="max-h-[420px] overflow-y-auto">
            {(q.data?.items ?? []).length === 0 && <li className="px-4 py-6 text-center text-[14px] text-steel">You are all caught up.</li>}
            {(q.data?.items ?? []).map((n) => (
              <li key={n.id}>
                <Popover.Close asChild>
                  <button type="button" className={`block w-full border-b border-line px-4 py-3 text-left hover:bg-wash ${n.readAt ? '' : 'shadow-[inset_3px_0_0_var(--color-mkh-red)]'}`}
                    onClick={() => { if (!n.readAt) read.mutate(n.id); if (n.linkPath) navigate(n.linkPath); }}>
                    <p className={`text-[14px] ${n.readAt ? '' : 'font-semibold'}`}>{n.title}</p>
                    {n.body && <p className="text-[13px] text-steel">{n.body}</p>}
                    <p className="mt-0.5 text-[12px] text-steel">{formatDateTime(n.createdAt)}</p>
                  </button>
                </Popover.Close>
              </li>
            ))}
          </ul>
        </Popover.Content>
      </Popover.Portal>
    </Popover.Root>
  );
}
