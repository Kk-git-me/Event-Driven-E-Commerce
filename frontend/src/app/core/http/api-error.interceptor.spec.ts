import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ApiErrorException } from './api-error.models';
import { apiErrorInterceptor } from './api-error.interceptor';
import { correlationInterceptor } from './correlation.interceptor';

describe('apiErrorInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([correlationInterceptor, apiErrorInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('normalizes identity-service validation errors with fieldErrors', () => {
    let caught: unknown;
    http.post('/api/auth/register', {}).subscribe({
      error: (err: unknown) => {
        caught = err;
      },
    });

    const req = httpMock.expectOne('/api/auth/register');
    req.flush(
      {
        errorCode: 'VALIDATION_FAILED',
        message: 'Input validation failed',
        fieldErrors: { username: 'Username cannot be blank' },
      },
      { status: 400, statusText: 'Bad Request' },
    );

    expect(caught).toBeInstanceOf(ApiErrorException);
    const apiErr = (caught as ApiErrorException).apiError;
    expect(apiErr.status).toBe(400);
    expect(apiErr.errorCode).toBe('VALIDATION_FAILED');
    expect(apiErr.fieldErrors?.['username']).toBe('Username cannot be blank');
    expect(apiErr.correlationId).toBeTruthy();
  });

  it('normalizes Spring Boot 5xx error bodies without leaking internal details', () => {
    let caught: unknown;
    http.get('/api/products/123').subscribe({
      error: (err: unknown) => {
        caught = err;
      },
    });

    const req = httpMock.expectOne('/api/products/123');
    req.flush(
      {
        timestamp: '2026-11-27T15:00:00Z',
        status: 500,
        error: 'Internal Server Error',
        path: '/api/products/123',
      },
      { status: 500, statusText: 'Internal Server Error' },
    );

    expect(caught).toBeInstanceOf(ApiErrorException);
    const apiErr = (caught as ApiErrorException).apiError;
    expect(apiErr.status).toBe(500);
    expect(apiErr.errorCode).toBe('SERVER_ERROR');
    expect(apiErr.message).toBe('Something went wrong on our side. Please try again shortly.');
  });

  it('normalizes network failures as isNetworkError', () => {
    let caught: unknown;
    http.get('/api/products').subscribe({
      error: (err: unknown) => {
        caught = err;
      },
    });

    const req = httpMock.expectOne('/api/products');
    req.error(new ProgressEvent('error'));

    expect(caught).toBeInstanceOf(ApiErrorException);
    const apiErr = (caught as ApiErrorException).apiError;
    expect(apiErr.status).toBe(0);
    expect(apiErr.isNetworkError).toBe(true);
    expect(apiErr.errorCode).toBe('NETWORK_ERROR');
  });
});
