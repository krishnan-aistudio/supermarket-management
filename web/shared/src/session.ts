import type { TokenResponse, UserResponse } from './schema.d.ts';

export interface SessionState {
  accessToken: string;
  /** Milliseconds since 1970. */
  accessTokenExpiresAt: number;
  refreshToken: string;
  user: UserResponse;
}

export interface Session {
  get(): SessionState | null;
  signIn(tokens: TokenResponse): void;
  updateUser(user: UserResponse): void;
  clear(): void;
  /** Calls back when this or another tab signs in, signs out or changes the user. */
  subscribe(listener: () => void): () => void;
  /** Returns a usable access token, renewing it when it is about to expire. Null when signed out. */
  accessToken(options?: { rejected?: string }): Promise<string | null>;
}

type Refresh = (refreshToken: string) => Promise<TokenResponse | 'ended'>;

const RENEW_BEFORE_MS = 30_000;

/** Runs one at a time across all tabs, because each refresh token works only once. */
function exclusively<T>(key: string, work: () => Promise<T>): Promise<T> {
  return typeof navigator !== 'undefined' && navigator.locks ? navigator.locks.request(key, work) as Promise<T> : work();
}

export function createSession(key: string, refresh: Refresh, storage: Storage = localStorage): Session {
  const listeners = new Set<() => void>();
  let cachedText: string | null = null;
  let cached: SessionState | null = null;
  let renewal: Promise<string | null> | null = null;

  function get(): SessionState | null {
    const text = storage.getItem(key);
    // The same object must come back while nothing changes, or React would render for ever.
    if (text !== cachedText) {
      cachedText = text;
      try {
        cached = text ? (JSON.parse(text) as SessionState) : null;
      } catch {
        cached = null;
      }
    }
    return cached;
  }

  function set(state: SessionState | null) {
    if (state) storage.setItem(key, JSON.stringify(state));
    else storage.removeItem(key);
    listeners.forEach((listener) => listener());
  }

  function signIn(tokens: TokenResponse) {
    set({
      accessToken: tokens.accessToken,
      accessTokenExpiresAt: Date.parse(tokens.accessTokenExpiresAt),
      refreshToken: tokens.refreshToken,
      user: tokens.user,
    });
  }

  const isFresh = (state: SessionState, rejected?: string) =>
    state.accessToken !== rejected && state.accessTokenExpiresAt - Date.now() > RENEW_BEFORE_MS;

  function renew(rejected?: string): Promise<string | null> {
    renewal ??= exclusively(`${key}:refresh`, async () => {
      const state = get();
      if (!state) return null;
      // Another tab may have renewed it while this one waited.
      if (isFresh(state, rejected)) return state.accessToken;
      const result = await refresh(state.refreshToken);
      // Signed out while waiting: do not bring the session back.
      if (get()?.refreshToken !== state.refreshToken) return get()?.accessToken ?? null;
      if (result === 'ended') {
        set(null);
        return null;
      }
      signIn(result);
      return result.accessToken;
    }).finally(() => {
      renewal = null;
    });
    return renewal;
  }

  if (typeof window !== 'undefined') {
    window.addEventListener('storage', (event) => {
      if (event.key === key || event.key === null) listeners.forEach((listener) => listener());
    });
  }

  return {
    get,
    signIn,
    updateUser(user) {
      const state = get();
      if (state) set({ ...state, user });
    },
    clear: () => set(null),
    subscribe(listener) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    async accessToken({ rejected } = {}) {
      const state = get();
      if (!state) return null;
      return isFresh(state, rejected) ? state.accessToken : renew(rejected);
    },
  };
}
