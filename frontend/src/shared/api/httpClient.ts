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

let inMemoryAccessToken: string | null = null;

/**
 * Access JWT is stored strictly in memory — NEVER in localStorage or sessionStorage (ADR-007 / AC-15).
 */
export function setInMemoryAccessToken(token: string | null): void {
  inMemoryAccessToken = token;
}

export function createCorrelationId(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `fm-${Date.now()}-${Math.random().toString(16).slice(2, 10)}`;
}

const API_BASE_URL = (import.meta.env.VITE_API_BASE_URL as string | undefined) ?? '';

export async function apiRequest<T>(path: string, init: RequestInit = {}): Promise<T> {
  const correlationId = createCorrelationId();
  const headers = new Headers(init.headers);
  headers.set('Accept', 'application/json');
  headers.set('X-Correlation-Id', correlationId);
  if (init.body && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (inMemoryAccessToken) {
    headers.set('Authorization', `Bearer ${inMemoryAccessToken}`);
  }

  const response = await fetch(`${API_BASE_URL}${path}`, {
    ...init,
    headers,
    credentials: 'include',
  });

  if (!response.ok) {
    let problem: ApiProblemDetail;
    try {
      problem = (await response.json()) as ApiProblemDetail;
    } catch {
      problem = {
        type: 'https://errors.finmind.app/http-error',
        title: response.statusText || 'Request Failed',
        status: response.status,
        detail: `HTTP ${response.status} while requesting ${path}`,
        errorCode: 'HTTP_ERROR',
        correlationId,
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
