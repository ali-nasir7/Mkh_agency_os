import { LogOut, Menu, X } from 'lucide-react';
import { useState } from 'react';
import { NavLink, Outlet, useNavigate } from 'react-router';
import { useAuth } from '@/lib/auth/AuthContext';
import { cn } from '@/lib/cn';
import { PROFILE_LABEL } from '@/lib/permissions';
import { NAVIGATION } from './navigation';
import { GlobalSearch } from '@/features/shell/GlobalSearch';
import { NotificationBell } from '@/features/shell/NotificationBell';

export function AppShell() {
  const { me, can, logout } = useAuth();
  const navigate = useNavigate(); // sign-out returns to the MKH Portal landing page
  const [open, setOpen] = useState(false);
  // an item already shown under the same path (e.g. Leads / My leads) is not repeated
  const seen = new Set<string>();
  const groups = NAVIGATION.map((g) => ({ ...g, items: g.items.filter((i) => can(i.requires) && !seen.has(i.path) && (seen.add(i.path), true)) })).filter((g) => g.items.length > 0);

  const sidebar = (
    <nav aria-label="Main" className="flex h-full flex-col bg-ink text-paper">
      <div className="px-5 pb-6 pt-6">
        <img src="/brand/LOGO-MKH-WHITE.png" alt="MKH Digital Solution" width={140} className="h-auto w-[140px]" />
      </div>
      <div className="flex-1 overflow-y-auto px-3">
        {groups.map((g) => (
          <div key={g.label} className="mb-5">
            <p className="px-3 pb-2 text-[12px] font-semibold uppercase tracking-wide text-steel">{g.label}</p>
            <ul className="flex flex-col gap-0.5">
              {g.items.map((i) => (
                <li key={i.path}>
                  <NavLink to={i.path} onClick={() => setOpen(false)}
                    className={({ isActive }) => cn('flex items-center gap-3 rounded-[6px] px-3 py-2 text-[14px] font-semibold transition-colors',
                      isActive ? 'bg-paper/10 text-paper shadow-[inset_3px_0_0_var(--color-mkh-red)]' : 'text-paper/75 hover:bg-paper/5 hover:text-paper')}>
                    <i.icon size={18} strokeWidth={2} aria-hidden="true" />
                    {i.label}
                  </NavLink>
                </li>
              ))}
            </ul>
          </div>
        ))}
      </div>
      <div className="border-t border-paper/10 px-5 py-4">
        <p className="truncate text-[14px] font-semibold">{me?.fullName}</p>
        <p className="truncate text-[13px] text-paper/60">{me ? (me.designation ?? PROFILE_LABEL[me.profile]) : ''}</p>
        <button type="button" onClick={() => { navigate('/', { replace: true }); void logout(); }} className="mt-3 inline-flex items-center gap-2 text-[13px] font-semibold text-paper/75 hover:text-paper">
          <LogOut size={16} aria-hidden="true" /> Sign out
        </button>
      </div>
    </nav>
  );

  return (
    <div className="flex min-h-screen bg-wash">
      <aside className="sticky top-0 hidden h-screen w-64 shrink-0 lg:block">{sidebar}</aside>
      {open && (
        <div className="fixed inset-0 z-40 lg:hidden">
          <div className="absolute inset-0 bg-ink/50" onClick={() => setOpen(false)} />
          <aside className="absolute inset-y-0 left-0 w-72">{sidebar}</aside>
        </div>
      )}
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="sticky top-0 z-30 flex h-14 items-center gap-3 border-b border-line bg-paper px-4 md:px-8">
          <button type="button" className="lg:hidden" aria-label={open ? 'Close menu' : 'Open menu'} onClick={() => setOpen((o) => !o)}>{open ? <X /> : <Menu />}</button>
          <img src="/brand/LOGO-MKH-BLACK.png" alt="MKH Digital Solution" className="h-7 w-auto lg:hidden" />
          <div className="ml-auto flex flex-1 items-center justify-end gap-2"><div className="hidden flex-1 justify-end sm:flex"><GlobalSearch /></div><NotificationBell /></div>
        </header>
        <main className="mx-auto w-full max-w-[1280px] flex-1 px-4 py-6 md:px-8 md:py-8"><Outlet /></main>
      </div>
    </div>
  );
}
