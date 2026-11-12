import { zodResolver } from '@hookform/resolvers/zod';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useForm } from 'react-hook-form';
import { useNavigate } from 'react-router';
import { z } from 'zod';
import { Button } from '@/components/ui/Button';
import { DataTable, type Column } from '@/components/ui/DataTable';
import { TextField } from '@/components/ui/Field';
import { PageHeader, Section } from '@/components/ui/PageHeader';
import { useToast } from '@/components/ui/Toast';
import { api, refreshAccessToken } from '@/lib/api/client';
import { userMessage } from '@/lib/api/errors';
import { authApi } from '@/lib/auth/api';
import { useAuth } from '@/lib/auth/AuthContext';
import { formatDateTime } from '@/lib/format';
import { PROFILE_LABEL } from '@/lib/permissions';
import { newPasswordSchema } from '../auth/schemas';

interface Session { id: string; userAgent: string | null; issuedAt: string; lastUsedAt: string | null; current: boolean }

const passwordChangeSchema = z
  .object({ currentPassword: z.string().min(1, 'Enter your current password.'), newPassword: newPasswordSchema, confirm: z.string() })
  .refine((v) => v.newPassword === v.confirm, { path: ['confirm'], message: 'The passwords do not match.' })
  .refine((v) => v.newPassword !== v.currentPassword, { path: ['newPassword'], message: 'Choose a password different from the current one.' });
type PasswordChange = z.infer<typeof passwordChangeSchema>;

export function ChangePasswordForm({ onDone }: { onDone?: () => void }) {
  const toast = useToast();
  const { reload } = useAuth();
  const form = useForm<PasswordChange>({ resolver: zodResolver(passwordChangeSchema), defaultValues: { currentPassword: '', newPassword: '', confirm: '' } });
  const submit = form.handleSubmit(async (v) => {
    try {
      await authApi.changePassword(v.currentPassword, v.newPassword);
      // The server issued the old token with the password-change flag; fetch a fresh one before loading /me again.
      await refreshAccessToken();
      form.reset();
      toast.success('Password changed. Other sessions were signed out.');
      await reload();
      onDone?.();
    } catch (e) { toast.error(userMessage(e)); }
  });
  return (
    <form onSubmit={submit} noValidate className="grid max-w-md gap-4">
      <TextField label="Current password" type="password" autoComplete="current-password" error={form.formState.errors.currentPassword?.message} {...form.register('currentPassword')} />
      <TextField label="New password" type="password" autoComplete="new-password" hint="At least 12 characters." error={form.formState.errors.newPassword?.message} {...form.register('newPassword')} />
      <TextField label="Repeat new password" type="password" autoComplete="new-password" error={form.formState.errors.confirm?.message} {...form.register('confirm')} />
      <div><Button type="submit" variant="primary" loading={form.formState.isSubmitting}>Change password</Button></div>
    </form>
  );
}

export function AccountPage() {
  const { me } = useAuth();
  const toast = useToast();
  const qc = useQueryClient();
  const sessions = useQuery({ queryKey: ['me', 'sessions'], queryFn: () => api<Session[]>('/me/sessions') });
  const revoke = useMutation({
    mutationFn: (id: string) => api<void>(`/me/sessions/${id}`, { method: 'DELETE' }),
    onSuccess: () => { toast.success('Session signed out.'); void qc.invalidateQueries({ queryKey: ['me', 'sessions'] }); },
    onError: (e) => toast.error(userMessage(e)),
  });
  if (!me) return null;

  const columns: Column<Session>[] = [
    { id: 'device', header: 'Device', cell: (s) => <span>{s.userAgent ?? 'Unknown device'}{s.current && <strong className="ml-2 text-[13px]">(this device)</strong>}</span> },
    { id: 'issued', header: 'Signed in', cell: (s) => formatDateTime(s.issuedAt) },
    { id: 'last', header: 'Last active', cell: (s) => formatDateTime(s.lastUsedAt) },
    { id: 'action', header: '', align: 'right', cell: (s) => s.current ? null : <Button size="sm" variant="ghost" onClick={() => revoke.mutate(s.id)} loading={revoke.isPending && revoke.variables === s.id}>Sign out</Button> },
  ];

  return (
    <>
      <PageHeader title="My account" subtitle="Your profile, password and signed-in devices." />
      <div className="grid gap-6">
        <Section title="Profile">
          <dl className="grid gap-4 text-[15px] sm:grid-cols-3">
            <div><dt className="text-[13px] text-steel">Name</dt><dd className="font-semibold">{me.fullName}</dd></div>
            <div><dt className="text-[13px] text-steel">Email</dt><dd className="font-semibold">{me.email}</dd></div>
            <div><dt className="text-[13px] text-steel">Role</dt><dd className="font-semibold">{me.designation ?? PROFILE_LABEL[me.profile]}</dd></div>
          </dl>
        </Section>
        <Section title="Password"><ChangePasswordForm /></Section>
        <Section title="Signed-in devices">
          <DataTable caption="Signed-in devices" columns={columns} rows={sessions.data} rowKey={(s) => s.id} loading={sessions.isPending}
            error={sessions.error} onRetry={() => void sessions.refetch()}
            empty={{ title: 'No other sessions.', message: 'Only this device is signed in.' }} />
        </Section>
      </div>
    </>
  );
}

export function ForcedPasswordChangePage() {
  const navigate = useNavigate();
  return (
    <>
      <PageHeader title="Set a new password" subtitle="Your password was set by an administrator or at setup. Choose your own before continuing." />
      <Section title="New password"><ChangePasswordForm onDone={() => navigate('/', { replace: true })} /></Section>
    </>
  );
}
