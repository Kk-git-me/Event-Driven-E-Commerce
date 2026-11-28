import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

describe('authInterceptor', () => {
  let http: HttpClient;
  let httpMock: HttpTestingController;
  let authService: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
      ],
    });

    http = TestBed.inject(HttpClient);
    httpMock = TestBed.inject(HttpTestingController);
    authService = TestBed.inject(AuthService);

    authService.login({ username: 'alex', password: 'pw' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      accessToken: 'initial-jwt',
      refreshToken: 'refresh-jwt',
      tokenType: 'Bearer',
      expiresInMs: 900000,
      user: {
        id: 'u-1',
        name: 'Alex',
        username: 'alex',
        email: null,
        userType: 'BUYER',
      },
    });
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('attaches Bearer token to /api/ calls and omits it from external S3 pre-signed URLs', () => {
    http.get('/api/orders').subscribe();
    const apiReq = httpMock.expectOne('/api/orders');
    expect(apiReq.request.headers.get('Authorization')).toBe('Bearer initial-jwt');
    apiReq.flush([]);

    http.put('https://bucket.s3.us-east-1.amazonaws.com/products/1/img.png', 'bytes').subscribe();
    const s3Req = httpMock.expectOne(
      'https://bucket.s3.us-east-1.amazonaws.com/products/1/img.png',
    );
    expect(s3Req.request.headers.has('Authorization')).toBe(false);
    s3Req.flush(null);
  });

  it('refreshes expired token on 401 and replays the original request once', () => {
    let responseData: unknown;
    http.get('/api/orders').subscribe((res) => (responseData = res));

    const firstAttempt = httpMock.expectOne('/api/orders');
    firstAttempt.flush({ message: 'Expired' }, { status: 401, statusText: 'Unauthorized' });

    const refreshReq = httpMock.expectOne('/api/auth/refresh');
    refreshReq.flush({
      accessToken: 'fresh-jwt',
      refreshToken: 'refresh-jwt-2',
      tokenType: 'Bearer',
      expiresInMs: 900000,
      user: {
        id: 'u-1',
        name: 'Alex',
        username: 'alex',
        email: null,
        userType: 'BUYER',
      },
    });

    const retried = httpMock.expectOne('/api/orders');
    expect(retried.request.headers.get('Authorization')).toBe('Bearer fresh-jwt');
    retried.flush([{ id: 'ord-1' }]);

    expect(responseData).toEqual([{ id: 'ord-1' }]);
  });
});
