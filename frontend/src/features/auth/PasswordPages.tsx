import { zodResolver } from '@hookform/resolvers/zod';
import { useQuery } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router';
import { z } from 'zod';
import { Button } from '@/components/ui/Button';
import { TextField } from '@/components/ui/Field';
import { ErrorState } from '@/components/ui/States';
import { TargetSpinner } from '@/components/ui/TargetSpinner';
import { userMessage } from '@/lib/api/errors';
import { authApi } from '@/lib/auth/api';
import { formatDateTime } from '@/lib/format';
import { AuthLayout } from './AuthLayout';
import { emailSchema, setPasswordSchema, type SetPasswordValues } from './schemas';

function SetPasswordForm({ submitLabel, onSubmit }: { submitLabel: string; onSubmit: (password: string) => Promise<void> }) {
  const [error, setError] = useState<string | null>(null);
  const form = useForm<SetPasswordValues>({ resolver: zodResolver(setPasswordSchema), defaultValues: { password: '', confirm: '' } });
  const submit = form.handleSubmit(async ({ password }) => {
    setError(null);
    try { await onSubmit(password); } catch (e) { setError(userMessage(e)); }
  });
  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-5">
      <TextField label="New password" type="password" autoComplete="new-password" hint="At least 12 characters." error={form.formState.errors.password?.message} {...form.register('password')} />
      <TextField label="Repeat password" type="password" autoComplete="new-password" error={form.formState.errors.confirm?.message} {...form.register('confirm')} />
      {error && <p role="alert" className="text-[14px] text-mkh-red">{error}</p>}
      <Button type="submit" variant="primary" loading={form.formState.isSubmitting}>{submitLabel}</Button>
    </form>
  );
}

export function ForgotPasswordPage() {
  const [sent, setSent] = useState(false);
  const form = useForm<{ email: string }>({ resolver: zodResolver(z.object({ email: emailSchema })), defaultValues: { email: '' } });
  const [error, setError] = useState<string | null>(null);
  const submit = form.handleSubmit(async ({ email }) => {
    setError(null);
    try { await authApi.forgotPassword(email); setSent(true); } catch (e) { setError(userMessage(e)); }
  });
  return (
    <AuthLayout title="Reset password.">
      {sent ? (
        <div className="flex flex-col gap-5">
          <p className="text-[15px]">If an account exists for that address, a reset link is on its way. The link works once and expires in 30 minutes.</p>
          <Link to="/login" className="text-[14px] font-semibold text-ink underline">Back to sign in</Link>
        </div>
      ) : (
        <form onSubmit={submit} noValidate className="flex flex-col gap-5">
          <TextField label="Email" type="email" autoComplete="username" error={form.formState.errors.email?.message} {...form.register('email')} />
          {error && <p role="alert" className="text-[14px] text-mkh-red">{error}</p>}
          <Button type="submit" variant="primary" loading={form.formState.isSubmitting}>Send reset link</Button>
          <Link to="/login" className="text-[14px] font-semibold text-steel hover:text-ink">Back to sign in</Link>
        </form>
      )}
    </AuthLayout>
  );
}

export function ResetPasswordPage() {
  const [params] = useSearchParams();
  const token = params.get('token') ?? '';
  const navigate = useNavigate();
  return (
    <AuthLayout title="Choose a new password.">
      {token ? (
        <SetPasswordForm submitLabel="Save password" onSubmit={async (password) => {
          await authApi.resetPassword(token, password);
          navigate('/login', { replace: true, state: { notice: 'Password changed. Sign in with your new password.' } });
        }} />
      ) : <p className="text-[15px] text-mkh-red">This reset link is incomplete. Request a new one.</p>}
    </AuthLayout>
  );
}

export function AcceptInvitationPage() {
  const { token = '' } = useParams();
  const navigate = useNavigate();
  const invitation = useQuery({ queryKey: ['invitation', token], queryFn: () => authApi.invitation(token), retry: false });
  return (
    <AuthLayout title="Set up your account.">
      {invitation.isPending && <TargetSpinner />}
      {invitation.isError && <ErrorState error={invitation.error} />}
      {invitation.data && (
        <div className="flex flex-col gap-5">
          <p className="text-[15px]">Welcome, <strong>{invitation.data.fullName}</strong>. Your account is <strong>{invitation.data.email}</strong>. Choose a password to activate it. This link expires {formatDateTime(invitation.data.expiresAt)}.</p>
          <SetPasswordForm submitLabel="Activate account" onSubmit={async (password) => {
            await authApi.acceptInvitation(token, password);
            navigate('/login', { replace: true });
          }} />
        </div>
      )}
    </AuthLayout>
  );
}

export function VerifyEmailPage() {
  const [params] = useSearchParams();
  const token = params.get('token') ?? '';
  const [state, setState] = useState<'working' | 'done' | 'failed'>('working');
  const [error, setError] = useState<unknown>(null);
  const started = useRef(false);
  useEffect(() => {
    if (started.current) return;
    started.current = true;
    authApi.verifyEmail(token).then(() => setState('done')).catch((e) => { setError(e); setState('failed'); });
  }, [token]);
  return (
    <AuthLayout title="Email verification.">
      {state === 'working' && <TargetSpinner />}
      {state === 'done' && (
        <div className="flex flex-col gap-5">
          <p className="text-[15px]">Your email is verified. You can now sign in.</p>
          <Link to="/login" className="text-[14px] font-semibold text-ink underline">Sign in</Link>
        </div>
      )}
      {state === 'failed' && <ErrorState error={error} />}
    </AuthLayout>
  );
}
