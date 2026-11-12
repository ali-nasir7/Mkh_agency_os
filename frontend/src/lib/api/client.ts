import { ApiError, type ProblemDetail } from './errors';

/**
 * Single HTTP client for the app.
 * - Access token lives in memory only (never localStorage).
 * - The refresh token is an HttpOnly cookie the browser sends to /api/v1/auth only.
 * - A 401 triggers one refresh; concurrent 401s share the same refresh call.
 */
const BASE = '/api/v1';
const CSRF_HEADER = { 'X-Requested-With': 'mkh-agency-os' };

let accessToken: string | null = null;
let refreshing: Promise<boolean> | null = null;
let onSessionEnded: () => void = () => {};

export const tokenStore = {
  get: () => accessToken,
  set: (token: string | null) => { accessToken = token; },
};

export function setSessionEndedHandler(handler: () => void): void {
  onSessionEnded = handler;
}

export async function refreshAccessToken(): Promise<boolean> {
  if (!refreshing) {
    refreshing = (async () => {
      try {
        const res = await fetch(`${BASE}/auth/refresh`, { method: 'POST', credentials: 'include', headers: CSRF_HEADER });
        if (!res.ok) return false;
        const body = (await res.json()) as { accessToken: string };
        accessToken = body.accessToken;
        return true;
      } catch {
        return false;
      } finally {
        setTimeout(() => { refreshing = null; }, 0);
      }
    })();
  }
  return refreshing;
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  query?: Record<string, string | number | boolean | null | undefined | readonly string[]>;
  signal?: AbortSignal;
  /** Public endpoints (login, invitation) skip the auth header and refresh logic. */
  anonymous?: boolean;
}

export function buildUrl(path: string, query?: RequestOptions['query']): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(query ?? {})) {
    if (value === undefined || value === null || value === '') continue;
    if (Array.isArray(value)) value.forEach((v) => params.append(key, String(v)));
    else params.set(key, String(value));
  }
  const qs = params.toString();
  return `${BASE}${path}${qs ? `?${qs}` : ''}`;
}

async function send(path: string, options: RequestOptions): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json', ...CSRF_HEADER };
  if (options.body !== undefined && !(options.body instanceof FormData)) headers['Content-Type'] = 'application/json';
  if (!options.anonymous && accessToken) headers.Authorization = `Bearer ${accessToken}`;
  try {
    return await fetch(buildUrl(path, options.query), {
      method: options.method ?? 'GET',
      headers,
      credentials: 'include',
      signal: options.signal,
      body: options.body === undefined ? undefined : options.body instanceof FormData ? options.body : JSON.stringify(options.body),
    });
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') throw e;
    throw ApiError.network();
  }
}

async function toError(res: Response): Promise<ApiError> {
  try {
    const problem = (await res.json()) as ProblemDetail;
    return new ApiError({ ...problem, status: res.status, code: problem.code ?? `HTTP_${res.status}` });
  } catch {
    return new ApiError({ title: res.statusText || 'Request failed', status: res.status, code: `HTTP_${res.status}` });
  }
}

export async function api<T>(path: string, options: RequestOptions = {}): Promise<T> {
  let res = await send(path, options);
  if (res.status === 401 && !options.anonymous) {
    if (await refreshAccessToken()) {
      res = await send(path, options);
    } else {
      accessToken = null;
      onSessionEnded();
    }
  }
  if (!res.ok) throw await toError(res);
  if (res.status === 204) return undefined as T;
  // Spring's void handlers answer 200 with an EMPTY body (issue, update, send, approve...). Parsing that as JSON threw
  // "Unexpected end of JSON input" and turned a successful action into an error on screen.
  const text = await res.text();
  if (text.trim() === '') return undefined as T;
  return JSON.parse(text) as T;
}

/** Authorised file download (PDFs, CSV exports). Files are never served from public URLs. */
export async function download(path: string, query?: RequestOptions['query']): Promise<void> {
  let res = await fetch(buildUrl(path, query), { headers: { Authorization: `Bearer ${accessToken ?? ''}`, ...CSRF_HEADER }, credentials: 'include' });
  if (res.status === 401 && (await refreshAccessToken())) {
    res = await fetch(buildUrl(path, query), { headers: { Authorization: `Bearer ${accessToken ?? ''}`, ...CSRF_HEADER }, credentials: 'include' });
  }
  if (!res.ok) throw await toError(res);
  const disposition = res.headers.get('Content-Disposition') ?? '';
  const name = /filename\*?=(?:UTF-8'')?"?([^";]+)"?/i.exec(disposition)?.[1] ?? 'download';
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement('a');
  a.href = url;
  a.download = decodeURIComponent(name);
  a.click();
  URL.revokeObjectURL(url);
}

export interface Page<T> { items: T[]; page: number; size: number; totalItems: number; totalPages: number }
