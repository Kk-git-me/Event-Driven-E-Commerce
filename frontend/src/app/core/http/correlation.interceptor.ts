import { HttpInterceptorFn } from '@angular/common/http';

export const CORRELATION_HEADER = 'X-Correlation-Id';

function createCorrelationId(): string {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return globalThis.crypto.randomUUID();
  }
  return `cid-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

function isPlatformApiRequest(url: string): boolean {
  return url.startsWith('/api/') || url.includes('/api/');
}

export const correlationInterceptor: HttpInterceptorFn = (req, next) => {
  // Never add custom correlation headers to external pre-signed S3 URLs
  if (!isPlatformApiRequest(req.url) || req.headers.has(CORRELATION_HEADER)) {
    return next(req);
  }

  const reqWithCorrelation = req.clone({
    setHeaders: {
      [CORRELATION_HEADER]: createCorrelationId(),
    },
  });

  return next(reqWithCorrelation);
};
