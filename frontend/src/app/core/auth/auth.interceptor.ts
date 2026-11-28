import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { ApiErrorException } from '../http/api-error.models';
import { AuthService } from './auth.service';

const RETRIED_HEADER = 'X-Auth-Retried';

function isPlatformApiUrl(url: string): boolean {
  return url.startsWith('/api/') || url.includes('/api/');
}

function isAuthLifecycleEndpoint(url: string): boolean {
  return (
    url.includes('/api/auth/login') ||
    url.includes('/api/auth/register') ||
    url.includes('/api/auth/refresh') ||
    url.includes('/api/auth/logout') ||
    url.includes('/api/auth/oauth/')
  );
}

function attachBearer(req: HttpRequest<unknown>, token: string): HttpRequest<unknown> {
  return req.clone({
    setHeaders: {
      Authorization: `Bearer ${token}`,
    },
  });
}

function getStatusCode(error: unknown): number | null {
  if (error instanceof HttpErrorResponse) {
    return error.status;
  }
  if (error instanceof ApiErrorException) {
    return error.apiError.status;
  }
  return null;
}

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const authService = inject(AuthService);
  const router = inject(Router);

  // Never attach platform Bearer tokens to external pre-signed S3 URLs
  if (!isPlatformApiUrl(req.url) || isAuthLifecycleEndpoint(req.url)) {
    return next(req);
  }

  const token = authService.accessToken();
  const authedReq = token ? attachBearer(req, token) : req;

  return next(authedReq).pipe(
    catchError((error: unknown) => {
      const status = getStatusCode(error);

      if (status === 401 && !req.headers.has(RETRIED_HEADER) && authService.isAuthenticated()) {
        return authService.refreshAccessToken().pipe(
          switchMap((newToken) => {
            const retried = attachBearer(req, newToken).clone({
              setHeaders: {
                [RETRIED_HEADER]: 'true',
              },
            });
            return next(retried);
          }),
          catchError((refreshErr: unknown) => {
            authService.clearSession();
            const currentUrl = router.url;
            if (!currentUrl.startsWith('/login')) {
              void router.navigate(['/login'], {
                queryParams: { returnUrl: authService.sanitizeReturnUrl(currentUrl) },
              });
            }
            return throwError(() => refreshErr);
          }),
        );
      }

      // Strip internal retry marker if present before passing onward
      if (status === 403 && !router.url.startsWith('/access-denied')) {
        void router.navigateByUrl('/access-denied');
      }

      return throwError(() => error);
    }),
  );
};
