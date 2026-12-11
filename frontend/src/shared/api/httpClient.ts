export interface FieldValidationError {
  field: string;
  code: string;
  message: string;
}

export interface ApiProblemDetail {
  type: string;
  title: string;
  status: number;
  detail: string;
  instance?: string;
  errorCode: string;
  correlationId?: string;
  timestamp?: string;
  retryable: boolean;
  retryAfterSeconds?: number | null;
  fieldErrors?: FieldValidationError[];
}

export class FinMindApiError extends Error {
  public readonly problem: ApiProblemDetail;

  constructor(problem: ApiProblemDetail) {
    super(problem.detail || problem.title);
    this.name = 'FinMindApiError';
    this.problem = problem;
  }
}

/**
 * Access JWT is stored strictly in module memory — NEVER in localStorage or sessionStorage (ADR-007 / M2 Gate 1).
 */
let inMemoryAccessToken: string | null = null;
let singleFlightRefreshPromise: Promise<string | null> | null = null;
let refreshHandler: (() => Promise<string | null>) | null = null;
let sessionExpiredHandler: ((reasonCode: string) => void) | null = null;

export function setInMemoryAccessToken(token: string | null): void {
  inMemoryAccessToken = token;
}

export function getInMemoryAccessToken(): string | null {
  return inMemoryAccessToken;
}

export function configureAuthInterceptors(options: {
  onRefresh: () => Promise<string | null>;
  onSessionExpired: (reasonCode: string) => void;
}): void {
  refreshHandler = options.onRefresh;
  sessionExpiredHandler = options.onSessionExpired;
}

export function createCorrelationId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `fm-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? '';

async function performSingleFlightRefresh(): Promise<string | null> {
  if (!refreshHandler) {
    return null;
  }
  if (!singleFlightRefreshPromise) {
    singleFlightRefreshPromise = refreshHandler().finally(() => {
      singleFlightRefreshPromise = null;
    });
  }
  return singleFlightRefreshPromise;
}

export interface ApiRequestOptions extends RequestInit {
  skipAuthRefresh?: boolean;
}

export async function apiRequest<T>(path: string, options: ApiRequestOptions = {}): Promise<T> {
  const { skipAuthRefresh = false, ...init } = options;
  const response = await executeFetch(path, init);

  if (response.status === 401 && !skipAuthRefresh && !path.startsWith('/api/v1/auth/')) {
    const refreshedToken = await performSingleFlightRefresh();
    if (refreshedToken) {
      const retryResponse = await executeFetch(path, init);
      return parseResponse<T>(retryResponse, path);
    }
    inMemoryAccessToken = null;
    sessionExpiredHandler?.('SESSION_EXPIRED');
  }

  return parseResponse<T>(response, path);
}

export async function apiRequestText(
  path: string,
  options: ApiRequestOptions = {},
): Promise<string> {
  const { skipAuthRefresh = false, ...init } = options;
  const response = await executeFetch(path, init, 'text/csv, application/problem+json');

  if (response.status === 401 && !skipAuthRefresh && !path.startsWith('/api/v1/auth/')) {
    const refreshedToken = await performSingleFlightRefresh();
    if (refreshedToken) {
      const retryResponse = await executeFetch(path, init, 'text/csv, application/problem+json');
      return parseTextResponse(retryResponse, path);
    }
    inMemoryAccessToken = null;
    sessionExpiredHandler?.('SESSION_EXPIRED');
  }

  return parseTextResponse(response, path);
}

async function executeFetch(
  path: string,
  init: RequestInit,
  acceptHeader = 'application/json',
): Promise<Response> {
  const correlationId = createCorrelationId();
  const headers = new Headers(init.headers);
  if (!headers.has('Accept')) {
    headers.set('Accept', acceptHeader);
  }
  headers.set('X-Correlation-Id', correlationId);
  // M2 Gate 1 CSRF header required for cookie-authenticated endpoints (/auth/refresh, /auth/logout)
  headers.set('X-Requested-With', 'FinMind-SPA');
  const isMultipartForm = typeof FormData !== 'undefined' && init.body instanceof FormData;
  if (init.body && !isMultipartForm && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (inMemoryAccessToken && !headers.has('Authorization')) {
    headers.set('Authorization', `Bearer ${inMemoryAccessToken}`);
  }

  return fetch(`${API_BASE_URL}${path}`, {
    ...init,
    headers,
    credentials: 'include',
  });
}

async function parseResponse<T>(response: Response, path: string): Promise<T> {
  if (!response.ok) {
    let problem: ApiProblemDetail;
    try {
      const raw = (await response.json()) as Partial<ApiProblemDetail> & {
        error?: string;
        message?: string;
      };
      const title = raw.title || raw.error || response.statusText || 'Request Failed';
      const detail = raw.detail || raw.message || `${title} (HTTP ${response.status})`;
      problem = {
        type: raw.type ?? 'https://api.finmind.app/errors/http-error',
        title,
        status: raw.status ?? response.status,
        detail,
        instance: raw.instance ?? path,
        errorCode: raw.errorCode ?? 'HTTP_ERROR',
        retryable: raw.retryable ?? (response.status >= 500 || response.status === 429),
        ...(raw.correlationId !== undefined ? { correlationId: raw.correlationId } : {}),
        ...(raw.timestamp !== undefined ? { timestamp: raw.timestamp } : {}),
        ...(raw.retryAfterSeconds !== undefined
          ? { retryAfterSeconds: raw.retryAfterSeconds }
          : {}),
        ...(raw.fieldErrors !== undefined ? { fieldErrors: raw.fieldErrors } : {}),
      };
    } catch {
      problem = {
        type: 'https://api.finmind.app/errors/http-error',
        title: response.statusText || 'Request Failed',
        status: response.status,
        detail: `HTTP ${response.status} while requesting ${path}`,
        errorCode: 'HTTP_ERROR',
        retryable: response.status >= 500 || response.status === 429,
      };
    }
    throw new FinMindApiError(problem);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  return (await response.json()) as T;
}

async function parseTextResponse(response: Response, path: string): Promise<string> {
  if (!response.ok) {
    await parseResponse<never>(response, path);
  }
  return response.text();
}
