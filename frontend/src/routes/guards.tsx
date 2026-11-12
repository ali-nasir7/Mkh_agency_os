import type { ReactNode } from 'react';
import { Navigate, useLocation } from 'react-router';
import { useAuth } from '@/lib/auth/AuthContext';
import type { PermissionRequirement } from '@/lib/permissions';
import { TargetSpinner } from '@/components/ui/TargetSpinner';
import { EmptyState } from '@/components/ui/States';

export function FullPageLoader() {
  return <div className="flex min-h-screen items-center justify-center bg-paper"><TargetSpinner size={48} /></div>;
}

export function RequireAuth({ children }: { children: ReactNode }) {
  const { state, me } = useAuth();
  const location = useLocation();
  if (state.status === 'loading') return <FullPageLoader />;
  if (state.status === 'anonymous') return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />;
  if (me?.mustChangePassword && location.pathname !== '/account/password') return <Navigate to="/account/password" replace />;
  return <>{children}</>;
}

/** Display guard only. The API refuses the same requests on its own (docs/05 §4). */
export function RequirePermission({ requires, children }: { requires: PermissionRequirement; children: ReactNode }) {
  const { can } = useAuth();
  if (!can(requires)) {
    return <EmptyState title="Not available for your account." message="You do not have access to this page. Ask the Founder if you need it." />;
  }
  return <>{children}</>;
}
