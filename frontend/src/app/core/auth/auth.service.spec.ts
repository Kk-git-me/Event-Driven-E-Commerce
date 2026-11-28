import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthResponse } from './auth.models';
import { AuthService } from './auth.service';

const MOCK_BUYER_AUTH: AuthResponse = {
  accessToken: 'access-1',
  refreshToken: 'refresh-1',
  tokenType: 'Bearer',
  expiresInMs: 900000,
  user: {
    id: 'buyer-1',
    name: 'Alex',
    username: 'alex',
    email: null,
    userType: 'BUYER',
  },
};

describe('AuthService', () => {
  let service: AuthService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    globalThis.localStorage.clear();
    globalThis.sessionStorage.clear();

    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });

    service = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('stores tokens strictly in memory and never persists them to browser storage', () => {
    let resolved: AuthResponse | undefined;
    service.login({ username: 'alex', password: 'pw' }).subscribe((res) => (resolved = res));

    const req = httpMock.expectOne('/api/auth/login');
    expect(req.request.method).toBe('POST');
    req.flush(MOCK_BUYER_AUTH);

    expect(resolved?.accessToken).toBe('access-1');
    expect(service.isAuthenticated()).toBe(true);
    expect(service.isBuyer()).toBe(true);
    expect(globalThis.localStorage.length).toBe(0);
    expect(globalThis.sessionStorage.length).toBe(0);
  });

  it('deduplicates concurrent refreshAccessToken calls', () => {
    service.login({ username: 'alex', password: 'pw' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush(MOCK_BUYER_AUTH);

    const results: string[] = [];
    service.refreshAccessToken().subscribe((t) => results.push(t));
    service.refreshAccessToken().subscribe((t) => results.push(t));

    const refreshReqs = httpMock.match('/api/auth/refresh');
    expect(refreshReqs.length).toBe(1);

    refreshReqs[0].flush({
      ...MOCK_BUYER_AUTH,
      accessToken: 'access-2',
      refreshToken: 'refresh-2',
    });
    expect(results).toEqual(['access-2', 'access-2']);
    expect(service.accessToken()).toBe('access-2');
  });

  it('rejects unsafe external returnUrl redirects', () => {
    expect(service.sanitizeReturnUrl('/checkout')).toBe('/checkout');
    expect(service.sanitizeReturnUrl('//evil.example')).toBe('/');
    expect(service.sanitizeReturnUrl('https://evil.example/phish')).toBe('/');
    expect(service.sanitizeReturnUrl(null)).toBe('/');
  });

  it('clears session on logout', () => {
    service.login({ username: 'alex', password: 'pw' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush(MOCK_BUYER_AUTH);

    service.logout().subscribe();
    const logoutReq = httpMock.expectOne('/api/auth/logout');
    expect(logoutReq.request.body).toEqual({ refreshToken: 'refresh-1' });
    logoutReq.flush(null);

    expect(service.isAuthenticated()).toBe(false);
    expect(service.accessToken()).toBeNull();
    expect(service.currentUser()).toBeNull();
  });
});
