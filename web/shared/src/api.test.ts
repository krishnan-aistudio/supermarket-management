import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ApiError, createApi } from './index.ts';
import type { TokenResponse } from './schema.d.ts';

const user = { id: 'u1', phone: '+919876543210', emailVerified: false, hasPassword: false, roles: ['CUSTOMER'], permissions: [] };

function tokens(n: number, livesForMs: number): TokenResponse {
  return {
    accessToken: `access-${n}`,
    refreshToken: `refresh-${n}`,
    tokenType: 'Bearer',
    accessTokenExpiresAt: new Date(Date.now() + livesForMs).toISOString(),
    sessionExpiresAt: new Date(Date.now() + 1e9).toISOString(),
    newAccount: false,
    user,
  };
}

function memoryStorage(): Storage {
  const map = new Map<string, string>();
  return {
    getItem: (k) => map.get(k) ?? null,
    setItem: (k, v) => void map.set(k, v),
    removeItem: (k) => void map.delete(k),
    clear: () => map.clear(),
    key: () => null,
    length: 0,
  };
}

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

describe('the API client', () => {
  const server = vi.fn<(request: Request) => Promise<Response>>();
  let api: ReturnType<typeof createApi>;
  const refreshes = () => server.mock.calls.filter(([r]) => r.url.endsWith('/auth/refresh')).length;

  beforeEach(() => {
    vi.stubGlobal('fetch', server);
    api = createApi('http://shop.test', 'session', memoryStorage());
  });
  afterEach(() => {
    server.mockReset();
    vi.unstubAllGlobals();
  });

  it('sends the token, and none when signed out', async () => {
    server.mockImplementation(async (r) => json({ auth: r.headers.get('Authorization') }));
    expect((await api.client.GET('/api/v1/users/me')).data).toEqual({ auth: null });
    api.session.signIn(tokens(1, 600_000));
    expect((await api.client.GET('/api/v1/users/me')).data).toEqual({ auth: 'Bearer access-1' });
  });

  it('renews an expiring token once, however many requests are waiting', async () => {
    api.session.signIn(tokens(1, 1_000));
    server.mockImplementation(async (r) =>
      r.url.endsWith('/auth/refresh') ? json(tokens(2, 600_000)) : json({ auth: r.headers.get('Authorization') }));
    const replies = await Promise.all([1, 2, 3].map(() => api.client.GET('/api/v1/users/me')));
    expect(replies.map((r) => r.data)).toEqual(Array(3).fill({ auth: 'Bearer access-2' }));
    expect(refreshes()).toBe(1);
  });

  it('tries again with a new token when the server refuses the old one', async () => {
    api.session.signIn(tokens(1, 600_000));
    server.mockImplementation(async (r) => {
      if (r.url.endsWith('/auth/refresh')) return json(tokens(2, 600_000));
      return r.headers.get('Authorization') === 'Bearer access-2' ? json(await r.json()) : json({ code: 'UNAUTHENTICATED' }, 401);
    });
    const reply = await api.client.PATCH('/api/v1/users/me', { body: { fullName: 'Asha' } });
    expect(reply.data).toEqual({ fullName: 'Asha' });
  });

  it('signs out when the session has ended', async () => {
    api.session.signIn(tokens(1, 1_000));
    server.mockImplementation(async (r) =>
      r.url.endsWith('/auth/refresh') ? json({ code: 'SESSION_ENDED' }, 401) : json({ code: 'UNAUTHENTICATED', detail: 'Sign in' }, 401));
    await expect(api.client.GET('/api/v1/users/me')).rejects.toMatchObject({ status: 401 });
    expect(api.session.get()).toBeNull();
  });

  it('stays signed in when the server has a problem', async () => {
    api.session.signIn(tokens(1, 1_000));
    server.mockImplementation(async () => new Response('<html>', { status: 503 }));
    await expect(api.client.GET('/api/v1/users/me')).rejects.toMatchObject({ status: 503, code: 'UNKNOWN' });
    expect(api.session.get()?.refreshToken).toBe('refresh-1');
  });

  it('explains which fields are wrong, and when there is no connection', async () => {
    server.mockResolvedValueOnce(json({ code: 'VALIDATION_FAILED', detail: 'Some fields are invalid.', errors: [{ field: 'city', message: 'must not be blank' }] }, 400));
    const error = await api.client.GET('/api/v1/users/me').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).fields).toEqual({ city: 'must not be blank' });
    server.mockRejectedValueOnce(new TypeError('failed'));
    await expect(api.client.GET('/api/v1/home')).rejects.toMatchObject({ code: 'OFFLINE' });
  });
});
