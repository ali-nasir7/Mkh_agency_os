import { useEffect, useState, type FormEvent, type KeyboardEvent } from 'react';
import { Link, Navigate, useLocation, useNavigate, useSearchParams } from 'react-router';
import { useToast } from '@/components/ui/Toast';
import { userMessage } from '@/lib/api/errors';
import { authApi } from '@/lib/auth/api';
import { useAuth } from '@/lib/auth/AuthContext';
import { satisfies } from '@/lib/permissions';
import { loginSchema, otpSchema } from '@/features/auth/schemas';
import { DOORS, doorFor, homePath, isDoor, visibleDoors, type Door } from './doors';
import './landing.css';

/*
 * Portal login: the owner's Next.js login card (app/login/page.jsx) on the real authentication API.
 * Kept from the design: card, logo, "Portal Login" title, the role tabs (Employee and Growth Partner; Admin only at ?role=admin),
 * "Work Email" / "Password", the error box with the shake, the back link and the no-sign-up note.
 * Replaced: the hard-coded demo users and demo chips (front-end only, never real accounts) by POST /auth/login,
 * the emailed one-time code step and the email-verification notice, exactly as the previous login screen did.
 * After sign-in the user goes to the page they asked for, or to their own dashboard. The role tab never grants
 * anything; the server's profile decides (A-35).
 */
type Step = { kind: 'credentials' } | { kind: 'otp'; challengeId: string; maskedEmail: string } | { kind: 'verify-email'; maskedEmail: string };

export function PortalLoginPage() {
  const [params, setParams] = useSearchParams();
  const [door, setDoor] = useState<Door>(isDoor(params.get('role')) ? (params.get('role') as Door) : 'partner');
  const [tabs] = useState(() => visibleDoors(params.get('role'))); // fixed for this visit: switching tabs never adds or removes one
  const [step, setStep] = useState<Step>({ kind: 'credentials' });
  const [email, setEmail] = useState('');
  const [pass, setPass] = useState('');
  const [code, setCode] = useState('');
  const [err, setErr] = useState('');
  const [busy, setBusy] = useState(false);
  const [shake, setShake] = useState(0);
  const [finishing, setFinishing] = useState(false);
  const { completeLogin, state } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const toast = useToast();
  const from = (location.state as { from?: string } | null)?.from;

  useEffect(() => { document.title = 'Portal Login - MKH Portal'; return () => { document.title = 'MKH Agency OS'; }; }, []);

  const fail = (m: string) => { setErr(m); setShake((s) => s + 1); };
  const pick = (d: Door) => { setDoor(d); setErr(''); setParams({ role: d }, { replace: true }); };
  const onTabKey = (e: KeyboardEvent, d: Door) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); pick(d); } };

  const finish = async (accessToken: string) => {
    setFinishing(true); // this card performs the redirect itself (requested page, own dashboard, wrong-door notice)
    const me = await completeLogin(accessToken);
    const granted = new Set(me.permissions);
    if (!DOORS[door].profiles.includes(me.profile)) {
      toast.info(`You signed in with a ${DOORS[doorFor(me.profile)].short} account, so we opened your ${me.profile === 'GROWTH_PARTNER' ? 'portal' : 'dashboard'}.`);
    }
    navigate(from && from !== '/' ? from : homePath((r) => satisfies(granted, r)), { replace: true });
  };

  const submit = async (e: FormEvent) => {
    e.preventDefault(); setErr('');
    const parsed = loginSchema.safeParse({ email, password: pass });
    if (!parsed.success) return fail(parsed.error.issues[0]?.message ?? 'Check your email and password.');
    setBusy(true);
    try {
      const r = await authApi.login(parsed.data.email, parsed.data.password);
      if (r.status === 'AUTHENTICATED') await finish(r.accessToken);
      else if (r.status === 'OTP_REQUIRED') { setStep({ kind: 'otp', challengeId: r.challengeId, maskedEmail: r.maskedEmail }); setPass(''); }
      else setStep({ kind: 'verify-email', maskedEmail: r.maskedEmail });
    } catch (x) { setFinishing(false); fail(userMessage(x)); } finally { setBusy(false); }
  };

  const submitCode = async (e: FormEvent) => {
    e.preventDefault(); setErr('');
    if (step.kind !== 'otp') return;
    const parsed = otpSchema.safeParse({ code });
    if (!parsed.success) return fail(parsed.error.issues[0]?.message ?? 'Enter the 6-digit code from the email.');
    setBusy(true);
    try { const { accessToken } = await authApi.verifyOtp(step.challengeId, parsed.data.code); await finish(accessToken); }
    catch (x) { setFinishing(false); fail(userMessage(x)); } finally { setBusy(false); }
  };

  const restart = () => { setStep({ kind: 'credentials' }); setCode(''); setErr(''); };

  // Someone already signed in who opens /login goes to the page they asked for, or their dashboard.
  if (state.status === 'authenticated' && !finishing) return <Navigate to={from && from !== '/' ? from : '/app'} replace />;
  if (state.status === 'loading') return <div className="mkh-landing"><div className="loginwrap" /></div>;

  return (
    <div className="mkh-landing">
      <div className="loginwrap">
        <div className="logincard" key={shake} style={shake ? { animation: 'mkhl-shake .45s' } : {}}>
          <Link to="/"><img src="/brand/portal-logo-white.png" alt="MKH" width={104} height={40} style={{ height: 38, width: 'auto' }} /></Link>

          {step.kind === 'credentials' && <>
            <h1>Portal Login</h1>
            <p style={{ color: '#8b8b93', fontSize: 14, marginTop: 6 }}>One portal for the whole agency. Choose your role, then sign in.</p>
            <div className="roletabs" role="radiogroup" aria-label="Sign in as" style={{ gridTemplateColumns: `repeat(${tabs.length},1fr)` }}>
              {tabs.map((d) => (
                <div key={d} role="radio" aria-checked={door === d} tabIndex={0} className={'rtab' + (door === d ? ' on' : '')}
                  onClick={() => pick(d)} onKeyDown={(e) => onTabKey(e, d)}>
                  {DOORS[d].short}<small>{DOORS[d].small}</small>
                </div>
              ))}
            </div>
            <form onSubmit={submit} noValidate>
              <label htmlFor="portal-email">Work Email</label>
              <input id="portal-email" className="inp" type="email" autoComplete="username" value={email} onChange={(e) => setEmail(e.target.value)} placeholder="you@company.com" required />
              <label htmlFor="portal-password">Password</label>
              <input id="portal-password" className="inp" type="password" autoComplete="current-password" value={pass} onChange={(e) => setPass(e.target.value)} placeholder="Your password" required />
              {err && <div className="err" role="alert">{err}</div>}
              <button className="btn" type="submit" disabled={busy} style={{ width: '100%', justifyContent: 'center', marginTop: 22 }}>
                {busy ? 'Signing in...' : 'Sign In'}
              </button>
            </form>
            <Link to="/forgot-password" style={{ display: 'inline-block', marginTop: 16, fontSize: 13.5, color: '#d8d8de', fontWeight: 700 }}>Forgot your password?</Link>
          </>}

          {step.kind === 'otp' && <>
            <h1>Check Your Email</h1>
            <p style={{ color: '#8b8b93', fontSize: 14, marginTop: 6, lineHeight: 1.6 }}>
              Enter the 6-digit code sent to <b style={{ color: '#fff' }}>{step.maskedEmail}</b>. It expires in 10 minutes.
            </p>
            <form onSubmit={submitCode} noValidate>
              <label htmlFor="portal-code">Code</label>
              <input id="portal-code" className="inp" inputMode="numeric" autoComplete="one-time-code" autoFocus maxLength={6} value={code}
                onChange={(e) => setCode(e.target.value)} placeholder="6-digit code" />
              {err && <div className="err" role="alert">{err}</div>}
              <button className="btn" type="submit" disabled={busy} style={{ width: '100%', justifyContent: 'center', marginTop: 22 }}>
                {busy ? 'Checking...' : 'Verify and Sign In'}
              </button>
            </form>
            <button type="button" onClick={restart} style={{ marginTop: 16, fontSize: 13.5, color: '#d8d8de', fontWeight: 700, background: 'none', border: 'none', cursor: 'pointer' }}>
              Use a different account
            </button>
          </>}

          {step.kind === 'verify-email' && <>
            <h1>Verify Your Email</h1>
            <p style={{ color: '#b9b9c0', fontSize: 14.5, marginTop: 10, lineHeight: 1.65 }}>
              We sent a verification link to <b style={{ color: '#fff' }}>{step.maskedEmail}</b>. Open it to activate access, then sign in again.
            </p>
            <button className="btn" type="button" onClick={restart} style={{ width: '100%', justifyContent: 'center', marginTop: 22 }}>Back to sign in</button>
          </>}

          <Link to="/" style={{ display: 'block', marginTop: 18, fontSize: 13.5, color: '#8b8b93' }}>&larr; Back to the portal home</Link>
          <p style={{ fontSize: 12, color: '#5d5d66', marginTop: 13 }}>Accounts are created by the MKH team. There is no public sign up.</p>
        </div>
      </div>
    </div>
  );
}
