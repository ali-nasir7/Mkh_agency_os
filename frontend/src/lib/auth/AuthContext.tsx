import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { refreshAccessToken, setSessionEndedHandler, tokenStore } from '../api/client';
import { satisfies, type PermissionRequirement } from '../permissions';
import { authApi } from './api';
import type { Me } from './types';

type AuthState =
  | { status: 'loading' }
  | { status: 'anonymous' }
  | { status: 'authenticated'; me: Me };

interface AuthContextValue {
  state: AuthState;
  me: Me | null;
  can: (required: PermissionRequirement) => boolean;
  /** Call after a successful login or OTP step with the issued access token. */
  completeLogin: (accessToken: string) => Promise<Me>;
  logout: () => Promise<void>;
  reload: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<AuthState>({ status: 'loading' });
  const queryClient = useQueryClient();

  const loadMe = useCallback(async () => {
    const me = await authApi.me();
    setState({ status: 'authenticated', me });
    return me;
  }, []);

  useEffect(() => {
    setSessionEndedHandler(() => {
      queryClient.clear();
      setState({ status: 'anonymous' });
    });
    let cancelled = false;
    (async () => {
      const ok = await refreshAccessToken();
      if (cancelled) return;
      if (!ok) { setState({ status: 'anonymous' }); return; }
      try { await loadMe(); } catch { if (!cancelled) setState({ status: 'anonymous' }); }
    })();
    return () => { cancelled = true; };
  }, [loadMe, queryClient]);

  const value = useMemo<AuthContextValue>(() => {
    const me = state.status === 'authenticated' ? state.me : null;
    const granted = new Set(me?.permissions ?? []);
    return {
      state,
      me,
      can: (required) => satisfies(granted, required),
      completeLogin: async (accessToken) => { tokenStore.set(accessToken); return loadMe(); },
      logout: async () => {
        try { await authApi.logout(); } finally {
          tokenStore.set(null);
          queryClient.clear();
          setState({ status: 'anonymous' });
        }
      },
      reload: async () => { await loadMe(); },
    };
  }, [state, loadMe, queryClient]);

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used inside AuthProvider');
  return ctx;
}
