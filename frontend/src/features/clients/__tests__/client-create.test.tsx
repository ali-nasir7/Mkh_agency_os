import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { server } from '@/test/server';
import { renderApp } from '@/test/render';
import { createdClientId, isClientId } from '@/features/clients/ClientsPages';

const ID = '6f1c2b3a-4d5e-4f60-8a7b-9c0d1e2f3a4b';
const manager = { id: 'u1', email: 'founder@mkh.test', fullName: 'Founder Name', profile: 'FOUNDER', designation: null,
  permissions: ['CLIENT_MANAGE', 'SELF_SERVICE'], mustChangePassword: false };
const row = { id: ID, clientCode: 'CL-0001', name: 'Alpha Contact', company: null, email: null, phone: null, country: null, defaultCurrency: 'PKR',
  status: 'ACTIVE', portalAccounts: 0, activeProjects: 0, activeRetainers: 0, outstandingPkr: { amount: '0.00', currency: 'PKR' }, createdAt: '2026-11-08T00:00:00Z', version: 0 };
/** The real shape of POST /api/v1/clients (ClientController.ClientDetail): the id lives at `client.id`. */
const detail = { client: row, addressLine1: null, addressLine2: null, city: null, postalCode: null, taxNumber: null, taxLabel: null, sourceLeadId: null,
  projects: [], invoices: [], retainers: [], payments: [], notes: [], documents: [], portalAccounts: [] };

function signedIn() {
  server.use(http.post('/api/v1/auth/refresh', () => HttpResponse.json({ accessToken: 't' })), http.get('/api/v1/me', () => HttpResponse.json(manager)));
}

describe('createdClientId', () => {
  it('reads the nested client.id from the create response', () => {
    expect(createdClientId(detail)).toBe(ID);
  });

  it('refuses a response without a valid id instead of returning undefined', () => {
    expect(() => createdClientId({ id: ID })).toThrow();
    expect(() => createdClientId({ client: {} })).toThrow();
    expect(() => createdClientId(undefined)).toThrow();
    expect(() => createdClientId({ client: { id: 'undefined' } })).toThrow();
  });

  it('isClientId accepts only UUIDs', () => {
    expect(isClientId(ID)).toBe(true);
    expect(isClientId('undefined')).toBe(false);
    expect(isClientId('')).toBe(false);
  });
});

describe('creating a client', () => {
  function track() {
    const urls: string[] = [];
    server.events.on('request:start', ({ request }) => { urls.push(`${request.method} ${new URL(request.url).pathname}`); });
    return urls;
  }

  async function submitNewClient() {
    await userEvent.click(await screen.findByRole('button', { name: /New client|Add client/ }, { timeout: 10000 })); // cold lazy-chunk load
    await userEvent.type(await screen.findByLabelText(/Contact name/), 'Alpha Contact');
    await userEvent.click(screen.getByRole('button', { name: 'Create client' }));
  }

  it('opens the persisted client using the id from the response', { timeout: 20000 }, async () => {
    signedIn();
    server.use(
      http.get('/api/v1/clients', () => HttpResponse.json({ items: [], page: 0, size: 20, totalItems: 0, totalPages: 0 })),
      http.post('/api/v1/clients', () => HttpResponse.json(detail, { status: 201 })),
      http.get(`/api/v1/clients/${ID}`, () => HttpResponse.json(detail)),
    );
    const urls = track();
    const { router } = renderApp('/clients');
    await submitNewClient();
    await waitFor(() => expect(router.state.location.pathname).toBe(`/clients/${ID}`));
    await waitFor(() => expect(urls).toContain(`GET /api/v1/clients/${ID}`));
    expect(urls.some((u) => u.includes('undefined'))).toBe(false);
    server.events.removeAllListeners();
  });

  it('makes no follow-up request when the response carries no id', { timeout: 20000 }, async () => {
    signedIn();
    server.use(
      http.get('/api/v1/clients', () => HttpResponse.json({ items: [], page: 0, size: 20, totalItems: 0, totalPages: 0 })),
      http.post('/api/v1/clients', () => HttpResponse.json({}, { status: 201 })),
    );
    const urls = track();
    const { router } = renderApp('/clients');
    await submitNewClient();
    expect(await screen.findByText(/did not include its id/)).toBeInTheDocument();
    expect(router.state.location.pathname).toBe('/clients');
    expect(urls.some((u) => u.includes('undefined'))).toBe(false);
    server.events.removeAllListeners();
  });

  it('does not request /clients/undefined when the route id is not a UUID', async () => {
    signedIn();
    const urls = track();
    renderApp('/clients/undefined');
    expect(await screen.findByRole('alert')).toBeInTheDocument();
    expect(urls.some((u) => u.includes('/clients/undefined'))).toBe(false);
    server.events.removeAllListeners();
  });
});
