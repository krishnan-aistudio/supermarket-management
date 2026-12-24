import createClient, { type Client } from 'openapi-fetch';
import type { paths, TokenResponse } from './schema.d.ts';
import { createSession, type Session } from './session.ts';

interface Problem {
  code?: string;
  detail?: string;
  errors?: { field: string; message: string }[];
}

/** A request that failed. Branch on `code`; show `message` to people. */
export class ApiError extends Error {
  readonly status: number;
  readonly code: string;
  /** What is wrong with each field of a form, by field name. */
  readonly fields: Record<string, string>;
  readonly retryAfterSeconds: number | null;

  constructor(status: number, problem: Problem = {}, retryAfter: string | null = null) {
    super(problem.detail ?? 'Something went wrong. Please try again.');
    this.status = status;
    this.code = problem.code ?? 'UNKNOWN';
    this.fields = Object.fromEntries((problem.errors ?? []).map((e) => [e.field, e.message]));
    this.retryAfterSeconds = retryAfter ? Number(retryAfter) : null;
  }
}

export interface Api {
  client: Client<paths>;
  session: Session;
}

/** An API client that signs its requests, renews the session when needed, and throws ApiError for every failure. */
export function createApi(baseUrl: string, storageKey: string, storage?: Storage): Api {
  const session = createSession(storageKey, renewTokens, storage);

  async function renewTokens(refreshToken: string): Promise<TokenResponse | 'ended'> {
    const response = await send(new Request(new URL('/api/v1/auth/refresh', baseUrl), {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken }),
    }));
    if (response.ok) return (await response.json()) as TokenResponse;
    if (response.status === 401 || response.status === 400) return 'ended';
    // A server problem says nothing about the session, so keep it and let the caller fail.
    throw await toError(response);
  }

  const client = createClient<paths>({
    baseUrl,
    fetch: async (request: Request) => {
      const isAuthCall = new URL(request.url).pathname.startsWith('/api/v1/auth/') && !request.url.endsWith('/logout');
      const token = isAuthCall ? null : await session.accessToken();
      const first = await send(signed(request, token));
      if (first.status !== 401 || !token) return check(first);
      // The session may have been ended elsewhere. Try once with a new token, or as a visitor.
      const renewed = await session.accessToken({ rejected: token });
      return check(await send(signed(request, renewed)));
    },
  });

  return { client, session };
}

function signed(request: Request, token: string | null): Request {
  const copy = request.clone();
  if (token) copy.headers.set('Authorization', `Bearer ${token}`);
  return copy;
}

async function send(request: Request): Promise<Response> {
  try {
    return await fetch(request);
  } catch (e) {
    if (e instanceof DOMException && e.name === 'AbortError') throw e;
    throw new ApiError(0, { code: 'OFFLINE', detail: 'We cannot reach the store. Check your connection and try again.' });
  }
}

async function check(response: Response): Promise<Response> {
  if (response.ok) return response;
  throw await toError(response);
}

async function toError(response: Response): Promise<ApiError> {
  let problem: Problem = {};
  try {
    problem = (await response.json()) as Problem;
  } catch {
    // A proxy answered with something else. The status is all there is.
  }
  return new ApiError(response.status, problem, response.headers.get('Retry-After'));
}
