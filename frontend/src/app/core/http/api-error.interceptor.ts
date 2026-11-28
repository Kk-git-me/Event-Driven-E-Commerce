import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { catchError, throwError } from 'rxjs';
import { ApiErrorException, normalizeHttpError } from './api-error.models';
import { CORRELATION_HEADER } from './correlation.interceptor';

export const apiErrorInterceptor: HttpInterceptorFn = (req, next) => {
  const correlationId = req.headers.get(CORRELATION_HEADER) ?? undefined;

  return next(req).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse) {
        return throwError(() => new ApiErrorException(normalizeHttpError(error, correlationId)));
      }
      return throwError(() => error);
    }),
  );
};
