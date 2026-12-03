import type { ApiErrorBody } from './types';

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

type UnauthorizedHandler = () => void;
let onUnauthorized: UnauthorizedHandler | null = null;

/** Registers the callback invoked when any request (except login) gets a 401. */
export function setUnauthorizedHandler(handler: UnauthorizedHandler | null): void {
  onUnauthorized = handler;
}

interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'DELETE';
  body?: unknown;
  /** Skip the global 401 redirect, used by the login call itself. */
  ignoreUnauthorized?: boolean;
}

/** Lets non-fetch callers (the XHR upload) trigger the same 401 handling. */
export function notifyUnauthorized(): void {
  onUnauthorized?.();
}

/** Builds an ApiError from a raw error body, which may not be JSON. */
export function errorFromBody(status: number, statusText: string, text: string): ApiError {
  let body: Partial<ApiErrorBody> = {};
  try {
    body = JSON.parse(text) as Partial<ApiErrorBody>;
  } catch {
    // Non-JSON error body; fall back to the status text.
  }
  return new ApiError(status, body.error ?? 'HTTP_' + String(status), body.message ?? statusText);
}

async function parseError(response: Response): Promise<ApiError> {
  return errorFromBody(response.status, response.statusText, await response.text());
}

export async function request<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (options.body !== undefined) {
    headers['Content-Type'] = 'application/json';
  }
  const response = await fetch(path, {
    method: options.method ?? 'GET',
    headers,
    body: options.body === undefined ? null : JSON.stringify(options.body),
    credentials: 'same-origin',
  });
  if (response.status === 401 && !options.ignoreUnauthorized) {
    onUnauthorized?.();
  }
  if (!response.ok) {
    throw await parseError(response);
  }
  const text = await response.text();
  if (response.status === 204 || text === '') {
    return undefined as T;
  }
  return JSON.parse(text) as T;
}

export function isApiError(error: unknown, status?: number): error is ApiError {
  return error instanceof ApiError && (status === undefined || error.status === status);
}
