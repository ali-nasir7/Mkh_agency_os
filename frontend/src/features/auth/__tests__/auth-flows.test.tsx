import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { server } from '@/test/server';
import { renderApp } from '@/test/render';

const founder = { id: 'u1', email: 'founder@mkh.test', fullName: 'Founder Name', profile: 'FOUNDER', designation: null, permissions: ['SELF_SERVICE'], mustChangePassword: false };

function anonymous() {
  server.use(http.post('/api/v1/auth/refresh', () => HttpResponse.json({ title: 'No session', status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })));
}

const partner = { id: 'g1', email: 'gp@client.test', fullName: 'Alpha Contact', profile: 'GROWTH_PARTNER', designation: null,
  permissions: ['PORTAL_PROJECT_VIEW', 'PORTAL_BILLING_VIEW', 'PORTAL_MESSAGE', 'SELF_SERVICE'], mustChangePassword: false };
const executive = { id: 'a1', email: 'ali@mkh.test', fullName: 'Ali Nasir', profile: 'EMPLOYEE_EXECUTIVE', designation: 'Executive',
  permissions: ['ADMIN_DASHBOARD_VIEW', 'WORK_VIEW_OWN', 'SELF_SERVICE'], mustChangePassword: false };

function signedIn(me: object) {
  server.use(http.post('/api/v1/auth/refresh', () => HttpResponse.json({ accessToken: 't' })), http.get('/api/v1/me', () => HttpResponse.json(me)));
}

describe('landing page (official entry point)', () => {
  it('shows the MKH Portal landing at "/" without advertising the admin login', { timeout: 20000 }, async () => {
    anonymous();
    renderApp('/');
    // first render loads the lazy landing chunk (fonts, framer-motion); give it longer than findBy's 1 s default
    expect(await screen.findByRole('heading', { name: /One Login/ }, { timeout: 15000 })).toBeInTheDocument();
    const hrefs = screen.getAllByRole('link').map((a) => a.getAttribute('href') ?? '');
    expect(hrefs).toEqual(expect.arrayContaining(['/login?role=employee', '/login?role=partner']));
    expect(hrefs.filter((h) => h.includes('role=admin'))).toEqual([]);
    expect(screen.queryByText(/Admin Login/i)).not.toBeInTheDocument();
  });

  it('credits Ali Nasir with a link to the portfolio in a new tab', async () => {
    anonymous();
    renderApp('/');
    const link = await screen.findByRole('link', { name: /Ali Nasir/ });
    expect(link).toHaveAttribute('href', 'https://alis-portfolio-eight.vercel.app/');
    expect(link).toHaveAttribute('target', '_blank');
    expect(link).toHaveAttribute('rel', expect.stringContaining('noopener'));
    expect(screen.getByRole('heading', { name: /Engineered with intent/ })).toBeInTheDocument();
  });

  it('the login card hides the Admin tab unless it is asked for directly', async () => {
    anonymous();
    renderApp('/login');
    expect(await screen.findByRole('heading', { name: 'Portal Login' })).toBeInTheDocument();
    expect(screen.getAllByRole('radio').map((r) => r.textContent)).toEqual(['EmployeeTeam', 'Growth PartnerClient']);
  });

  it('a door preselects its role tab on the portal login (admin still reachable directly)', async () => {
    anonymous();
    renderApp('/login?role=admin');
    expect(await screen.findByRole('heading', { name: 'Portal Login' })).toBeInTheDocument();
    expect(screen.getByRole('radio', { name: /Admin/ })).toHaveAttribute('aria-checked', 'true');
    await userEvent.click(screen.getByRole('radio', { name: /Employee/ }));
    expect(screen.getByRole('radio', { name: /Employee/ })).toHaveAttribute('aria-checked', 'true');
    expect(screen.getByRole('radio', { name: /Admin/ })).toBeInTheDocument(); // switching tabs keeps it for this visit
  });

  it('shows "Open your dashboard" instead of the login buttons when already signed in', async () => {
    signedIn(executive);
    renderApp('/');
    expect(await screen.findByRole('link', { name: 'Open your dashboard' })).toHaveAttribute('href', '/app');
  });
});

describe('route protection', () => {
  it('sends a visitor without a session to the portal login', async () => {
    anonymous();
    const { router } = renderApp('/account');
    expect(await screen.findByRole('heading', { name: 'Portal Login' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/login');
  });

  it('forces a password change before anything else when required', async () => {
    server.use(
      http.post('/api/v1/auth/refresh', () => HttpResponse.json({ accessToken: 't' })),
      http.get('/api/v1/me', () => HttpResponse.json({ ...founder, mustChangePassword: true })),
    );
    const { router } = renderApp('/account');
    expect(await screen.findByRole('heading', { name: 'Set a new password' })).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/account/password');
  });

  it('hides a page the profile has no permission for', async () => {
    server.use(
      http.post('/api/v1/auth/refresh', () => HttpResponse.json({ accessToken: 't' })),
      http.get('/api/v1/me', () => HttpResponse.json({ ...founder, permissions: [] })),
    );
    renderApp('/account');
    expect(await screen.findByText('Not available for your account.')).toBeInTheDocument();
  });

  it('/app/:role opens the dashboard of the server-side profile, whatever the URL says', async () => {
    signedIn(partner);
    server.use(http.get('/api/v1/portal/dashboard', () => HttpResponse.json({ activeProjects: 0, completedProjects: 0, openInvoices: 0, overdueInvoices: 0, outstanding: [], upcomingMilestones: [], recentMessages: [] })),
      http.get('/api/v1/portal/account', () => HttpResponse.json(null)));
    const { router } = renderApp('/app/admin');
    await waitFor(() => expect(router.state.location.pathname).toBe('/portal'));
  });

  it('a signed-in user opening /login goes to their own dashboard', async () => {
    signedIn(executive);
    const { router } = renderApp('/login?role=partner');
    await waitFor(() => expect(router.state.location.pathname).toBe('/dashboard'));
  });
});

describe('sign in', () => {
  it('validates the form before calling the API', async () => {
    anonymous();
    let called = false;
    server.use(http.post('/api/v1/auth/login', () => { called = true; return HttpResponse.json({}); }));
    renderApp('/login');
    await userEvent.click(await screen.findByRole('button', { name: 'Sign In' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Enter your email address.');
    expect(called).toBe(false);
  });

  it('shows the server message for invalid credentials and stays on the login', async () => {
    anonymous();
    server.use(http.post('/api/v1/auth/login', () => HttpResponse.json({ title: 'Invalid', status: 401, code: 'INVALID_CREDENTIALS', detail: 'Email or password is incorrect.' }, { status: 401 })));
    const { router } = renderApp('/login?role=employee');
    await userEvent.type(await screen.findByLabelText('Work Email'), 'ali@mkh.test');
    await userEvent.type(screen.getByLabelText('Password'), 'wrong password');
    await userEvent.click(screen.getByRole('button', { name: 'Sign In' }));
    expect(await screen.findByRole('alert')).toHaveTextContent('Email or password is incorrect.');
    expect(router.state.location.pathname).toBe('/login');
  });

  it('completes the OTP step and returns to the page that was asked for', async () => {
    anonymous();
    server.use(
      http.post('/api/v1/auth/login', async ({ request }) => {
        const body = (await request.json()) as { email: string };
        expect(body.email).toBe('founder@mkh.test');
        return HttpResponse.json({ status: 'OTP_REQUIRED', challengeId: 'c1', maskedEmail: 'f•••@mkh.test' });
      }),
      http.post('/api/v1/auth/otp/verify', async ({ request }) => {
        const body = (await request.json()) as { code: string };
        return body.code === '123456'
          ? HttpResponse.json({ accessToken: 'access' })
          : HttpResponse.json({ title: 'Invalid code', status: 400, code: 'OTP_INVALID', detail: 'That code is not valid.' }, { status: 400 });
      }),
      http.get('/api/v1/me', () => HttpResponse.json(founder)),
      http.get('/api/v1/me/sessions', () => HttpResponse.json([])),
    );
    const { router } = renderApp('/account');
    await userEvent.type(await screen.findByLabelText('Work Email'), 'founder@mkh.test');
    await userEvent.type(screen.getByLabelText('Password'), 'correct horse battery');
    await userEvent.click(screen.getByRole('button', { name: 'Sign In' }));

    await userEvent.type(await screen.findByLabelText('Code'), '000000');
    await userEvent.click(screen.getByRole('button', { name: 'Verify and Sign In' }));
    expect(await screen.findByText('That code is not valid.')).toBeInTheDocument();

    await userEvent.clear(screen.getByLabelText('Code'));
    await userEvent.type(screen.getByLabelText('Code'), '123456');
    await userEvent.click(screen.getByRole('button', { name: 'Verify and Sign In' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/account'));
    expect(await screen.findByRole('heading', { name: 'My account' })).toBeInTheDocument();
  });

  it('sends a Growth Partner to the portal and tells them when they used another door', async () => {
    anonymous();
    server.use(
      http.post('/api/v1/auth/login', () => HttpResponse.json({ status: 'AUTHENTICATED', accessToken: 'access' })),
      http.get('/api/v1/me', () => HttpResponse.json(partner)),
      http.get('/api/v1/portal/dashboard', () => HttpResponse.json({ activeProjects: 0, completedProjects: 0, openInvoices: 0, overdueInvoices: 0, outstanding: [], upcomingMilestones: [], recentMessages: [] })),
      http.get('/api/v1/portal/account', () => HttpResponse.json(null)),
    );
    const { router } = renderApp('/login?role=admin');
    await userEvent.type(await screen.findByLabelText('Work Email'), 'gp@client.test');
    await userEvent.type(screen.getByLabelText('Password'), 'a valid password');
    await userEvent.click(screen.getByRole('button', { name: 'Sign In' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/portal'));
    expect(await screen.findByText(/Growth Partner account, so we opened your portal/)).toBeInTheDocument();
  });

  it('tells an unverified user to verify their email', async () => {
    anonymous();
    server.use(http.post('/api/v1/auth/login', () => HttpResponse.json({ status: 'EMAIL_VERIFICATION_REQUIRED', maskedEmail: 'a•••@mkh.test' })));
    renderApp('/login');
    await userEvent.type(await screen.findByLabelText('Work Email'), 'ali@mkh.test');
    await userEvent.type(screen.getByLabelText('Password'), 'some password here');
    await userEvent.click(screen.getByRole('button', { name: 'Sign In' }));
    expect(await screen.findByRole('heading', { name: 'Verify Your Email' })).toBeInTheDocument();
  });
});

describe('sign out', () => {
  it('ends the session and returns to the landing page', async () => {
    signedIn(executive);
    let loggedOut = false;
    server.use(http.post('/api/v1/auth/logout', () => { loggedOut = true; return new HttpResponse(null, { status: 204 }); }),
      http.get('/api/v1/me/sessions', () => HttpResponse.json([])));
    const { router } = renderApp('/account');
    await userEvent.click(await screen.findByRole('button', { name: /Sign out/ }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/'));
    expect(loggedOut).toBe(true);
    expect((await screen.findAllByRole('link', { name: 'Growth Partner Login' })).length).toBeGreaterThan(0);
  });
});

describe('invitation', () => {
  it('requires matching 12+ character passwords, then activates', async () => {
    anonymous();
    let accepted = '';
    server.use(
      http.get('/api/v1/auth/invitations/tok123', () => HttpResponse.json({ email: 'ali@mkh.test', fullName: 'Ali', role: 'EMPLOYEE', expiresAt: '2026-11-10T10:00:00Z' })),
      http.post('/api/v1/auth/invitations/tok123/accept', async ({ request }) => { accepted = ((await request.json()) as { password: string }).password; return new HttpResponse(null, { status: 204 }); }),
    );
    const { router } = renderApp('/invitation/tok123');
    expect(await screen.findByText(/Welcome,/)).toBeInTheDocument();
    await userEvent.type(screen.getByLabelText('New password'), 'short');
    await userEvent.type(screen.getByLabelText('Repeat password'), 'short');
    await userEvent.click(screen.getByRole('button', { name: 'Activate account' }));
    expect(await screen.findByText('Use at least 12 characters.')).toBeInTheDocument();

    await userEvent.clear(screen.getByLabelText('New password'));
    await userEvent.clear(screen.getByLabelText('Repeat password'));
    await userEvent.type(screen.getByLabelText('New password'), 'a long enough password');
    await userEvent.type(screen.getByLabelText('Repeat password'), 'a long enough password');
    await userEvent.click(screen.getByRole('button', { name: 'Activate account' }));
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'));
    expect(accepted).toBe('a long enough password');
  });

  it('shows the API reason when the link is expired', async () => {
    anonymous();
    server.use(http.get('/api/v1/auth/invitations/old', () => HttpResponse.json({ title: 'Gone', status: 410, code: 'INVITATION_EXPIRED', detail: 'This setup link has expired. Ask for a new one.' }, { status: 410 })));
    renderApp('/invitation/old');
    expect(await screen.findByText('This setup link has expired. Ask for a new one.')).toBeInTheDocument();
  });
});
