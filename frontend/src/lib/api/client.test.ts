import { http, HttpResponse } from 'msw';
import { describe, expect, it } from 'vitest';
import { server } from '@/test/server';
import { api, buildUrl, tokenStore } from './client';
import { ApiError } from './errors';

describe('api client', () => {
  it('treats a successful empty body (void endpoint, 200) as success, not a JSON error', async () => {
    tokenStore.set('ok');
    server.use(
      http.post('/api/v1/payroll/payslips/p1/issue', () => new HttpResponse(null, { status: 200 })),
      http.put('/api/v1/payroll/payslips/p1', () => new HttpResponse('', { status: 200 })),
      http.delete('/api/v1/payroll/payslips/p1', () => new HttpResponse(null, { status: 204 })),
    );
    await expect(api('/payroll/payslips/p1/issue', { method: 'POST', body: { version: 1 } })).resolves.toBeUndefined();
    await expect(api('/payroll/payslips/p1', { method: 'PUT', body: {} })).resolves.toBeUndefined();
    await expect(api('/payroll/payslips/p1', { method: 'DELETE' })).resolves.toBeUndefined();
  });

  it('still parses JSON bodies', async () => {
    tokenStore.set('ok');
    server.use(http.get('/api/v1/things/9', () => HttpResponse.json({ id: '9', n: 1 })));
    await expect(api<{ id: string; n: number }>('/things/9')).resolves.toEqual({ id: '9', n: 1 });
  });

  it('refreshes once for concurrent 401s and retries the original requests', async () => {
    tokenStore.set('expired');
    let refreshCalls = 0;
    server.use(
      http.post('/api/v1/auth/refresh', ({ request }) => {
        refreshCalls += 1;
        expect(request.headers.get('X-Requested-With')).toBe('mkh-agency-os');
        return HttpResponse.json({ accessToken: 'fresh' });
      }),
      http.get('/api/v1/things/:id', ({ request, params }) =>
        request.headers.get('Authorization') === 'Bearer fresh'
          ? HttpResponse.json({ id: params.id })
          : HttpResponse.json({ title: 'Unauthorized', status: 401, code: 'UNAUTHENTICATED' }, { status: 401 })),
    );
    const results = await Promise.all([api<{ id: string }>('/things/1'), api<{ id: string }>('/things/2'), api<{ id: string }>('/things/3')]);
    expect(results.map((r) => r.id)).toEqual(['1', '2', '3']);
    expect(refreshCalls).toBe(1);
  });

  it('turns problem details into ApiError with field errors and trace id', async () => {
    tokenStore.set('ok');
    server.use(http.post('/api/v1/leads', () => HttpResponse.json(
      { title: 'Validation failed', status: 422, code: 'VALIDATION_FAILED', detail: 'Check the highlighted fields.', traceId: 'abc123', errors: [{ field: 'email', message: 'Enter a valid email.' }] },
      { status: 422 })));
    const error = await api('/leads', { method: 'POST', body: {} }).catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).code).toBe('VALIDATION_FAILED');
    expect((error as ApiError).fieldErrors[0]?.field).toBe('email');
    expect((error as ApiError).traceId).toBe('abc123');
  });

  it('builds query strings without empty values', () => {
    expect(buildUrl('/leads', { page: 0, size: 25, q: '', status: ['NEW', 'WON'], owner: undefined }))
      .toBe('/api/v1/leads?page=0&size=25&status=NEW&status=WON');
  });
});
