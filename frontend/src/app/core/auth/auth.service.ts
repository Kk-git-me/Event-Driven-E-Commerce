import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, catchError, finalize, map, of, shareReplay, tap, throwError } from 'rxjs';
import { API_BASE_URL, resolveApiUrl } from '../http/api-url.token';
import {
  AuthResponse,
  GoogleOnboardingRequest,
  LoginRequest,
  RegisterRequest,
  UserResponse,
  UserType,
} from './auth.models';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  // Tokens remain strictly in memory per AGENTS2.md §10 (no localStorage/sessionStorage persistence)
  private readonly _accessToken = signal<string | null>(null);
  private readonly _refreshToken = signal<string | null>(null);
  private readonly _user = signal<UserResponse | null>(null);
  private readonly _expiresAtMs = signal<number | null>(null);

  private refreshInFlight$: Observable<string> | null = null;

  readonly accessToken = this._accessToken.asReadonly();
  readonly currentUser = this._user.asReadonly();
  readonly isAuthenticated = computed(() => this._accessToken() !== null && this._user() !== null);
  readonly userType = computed<UserType | null>(() => this._user()?.userType ?? null);
  readonly isBuyer = computed(() => this._user()?.userType === 'BUYER');
  readonly isSeller = computed(() => this._user()?.userType === 'SELLER');

  login(request: LoginRequest): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(resolveApiUrl(this.apiBaseUrl, '/api/auth/login'), request)
      .pipe(tap((res) => this.applyAuthResponse(res)));
  }

  register(request: RegisterRequest): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(resolveApiUrl(this.apiBaseUrl, '/api/auth/register'), request)
      .pipe(tap((res) => this.applyAuthResponse(res)));
  }

  completeGoogleOnboarding(request: GoogleOnboardingRequest): Observable<AuthResponse> {
    return this.http
      .post<AuthResponse>(resolveApiUrl(this.apiBaseUrl, '/api/auth/oauth/google/onboard'), request)
      .pipe(tap((res) => this.applyAuthResponse(res)));
  }

  fetchCurrentUser(): Observable<UserResponse> {
    return this.http
      .get<UserResponse>(resolveApiUrl(this.apiBaseUrl, '/api/users/me'))
      .pipe(tap((user) => this._user.set(user)));
  }

  refreshAccessToken(): Observable<string> {
    if (this.refreshInFlight$) {
      return this.refreshInFlight$;
    }

    const token = this._refreshToken();
    if (!token) {
      this.clearSession();
      return throwError(() => new Error('No refresh token available'));
    }

    this.refreshInFlight$ = this.http
      .post<AuthResponse>(resolveApiUrl(this.apiBaseUrl, '/api/auth/refresh'), {
        refreshToken: token,
      })
      .pipe(
        tap((res) => this.applyAuthResponse(res)),
        map((res) => res.accessToken),
        catchError((err: unknown) => {
          this.clearSession();
          return throwError(() => err);
        }),
        finalize(() => {
          this.refreshInFlight$ = null;
        }),
        shareReplay(1),
      );

    return this.refreshInFlight$;
  }

  logout(redirectTo = '/'): Observable<void> {
    const refreshToken = this._refreshToken();
    this.clearSession();

    const request$ = refreshToken
      ? this.http
          .post<void>(resolveApiUrl(this.apiBaseUrl, '/api/auth/logout'), { refreshToken })
          .pipe(catchError(() => of(undefined)))
      : of(undefined);

    return request$.pipe(
      tap(() => {
        void this.router.navigateByUrl(this.sanitizeReturnUrl(redirectTo));
      }),
    );
  }

  clearSession(): void {
    this._accessToken.set(null);
    this._refreshToken.set(null);
    this._user.set(null);
    this._expiresAtMs.set(null);
  }

  isTokenExpiringSoon(bufferMs = 30_000): boolean {
    const expiresAt = this._expiresAtMs();
    if (expiresAt === null) {
      return false;
    }
    return Date.now() + bufferMs >= expiresAt;
  }

  sanitizeReturnUrl(rawUrl: string | null | undefined, fallback = '/'): string {
    if (!rawUrl) {
      return fallback;
    }
    const trimmed = rawUrl.trim();
    // Prevent open redirects (reject protocol-relative '//', schemes, or backslashes)
    if (!trimmed.startsWith('/') || trimmed.startsWith('//') || trimmed.includes('\\')) {
      return fallback;
    }
    if (trimmed.startsWith('/login') || trimmed.startsWith('/register')) {
      return fallback;
    }
    return trimmed;
  }

  defaultHomeForUser(user: UserResponse | null): string {
    return user?.userType === 'SELLER' ? '/seller' : '/products';
  }

  private applyAuthResponse(res: AuthResponse): void {
    this._accessToken.set(res.accessToken);
    this._refreshToken.set(res.refreshToken);
    this._user.set(res.user);
    this._expiresAtMs.set(Date.now() + res.expiresInMs);
  }
}
