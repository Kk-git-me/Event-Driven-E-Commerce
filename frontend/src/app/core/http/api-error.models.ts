import { HttpErrorResponse } from '@angular/common/http';

export interface ApiError {
  status: number;
  errorCode: string;
  message: string;
  fieldErrors?: Record<string, string>;
  correlationId?: string;
  isNetworkError: boolean;
}

export class ApiErrorException extends Error {
  readonly apiError: ApiError;

  constructor(apiError: ApiError) {
    super(apiError.message);
    this.name = 'ApiErrorException';
    this.apiError = apiError;
  }
}

interface BackendErrorShape {
  errorCode?: unknown;
  message?: unknown;
  fieldErrors?: unknown;
  status?: unknown;
  error?: unknown;
}

function isPlainRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function extractFieldErrors(raw: unknown): Record<string, string> | undefined {
  if (!isPlainRecord(raw)) {
    return undefined;
  }
  const result: Record<string, string> = {};
  for (const [key, val] of Object.entries(raw)) {
    if (typeof val === 'string' && val.trim().length > 0) {
      result[key] = val;
    }
  }
  return Object.keys(result).length > 0 ? result : undefined;
}

const DEFAULT_STATUS_MESSAGES: Record<number, { errorCode: string; message: string }> = {
  400: { errorCode: 'BAD_REQUEST', message: 'Please check your input and try again.' },
  401: { errorCode: 'UNAUTHORIZED', message: 'Your session has expired. Please sign in again.' },
  403: { errorCode: 'FORBIDDEN', message: 'You do not have permission to perform this action.' },
  404: { errorCode: 'NOT_FOUND', message: 'The requested resource could not be found.' },
  409: { errorCode: 'CONFLICT', message: 'This request conflicts with existing data.' },
  429: {
    errorCode: 'RATE_LIMITED',
    message: 'Too many requests. Please wait a moment and try again.',
  },
};

export function normalizeHttpError(error: HttpErrorResponse, correlationId?: string): ApiError {
  if (error.status === 0) {
    return {
      status: 0,
      errorCode: 'NETWORK_ERROR',
      message: 'Unable to reach the server. Check your connection and try again.',
      correlationId,
      isNetworkError: true,
    };
  }

  const body = isPlainRecord(error.error) ? (error.error as BackendErrorShape) : undefined;
  const fallback = DEFAULT_STATUS_MESSAGES[error.status] ?? {
    errorCode: error.status >= 500 ? 'SERVER_ERROR' : 'REQUEST_FAILED',
    message:
      error.status >= 500
        ? 'Something went wrong on our side. Please try again shortly.'
        : 'The request could not be completed.',
  };

  const errorCode =
    typeof body?.errorCode === 'string' && body.errorCode.trim().length > 0
      ? body.errorCode
      : fallback.errorCode;

  const rawMessage =
    typeof body?.message === 'string' && body.message.trim().length > 0 ? body.message : undefined;

  // Avoid surfacing raw internal Spring 5xx messages when no explicit safe message exists
  const message =
    error.status >= 500 && errorCode === 'SERVER_ERROR'
      ? fallback.message
      : (rawMessage ?? fallback.message);

  const fieldErrors = extractFieldErrors(body?.fieldErrors);

  return {
    status: error.status,
    errorCode,
    message,
    ...(fieldErrors ? { fieldErrors } : {}),
    ...(correlationId ? { correlationId } : {}),
    isNetworkError: false,
  };
}
