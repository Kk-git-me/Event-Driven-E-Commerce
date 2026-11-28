import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { App } from './app';
import { routes } from './app.routes';
import { AuthService } from './core/auth/auth.service';
import { AccessDeniedPageComponent } from './features/access-denied/access-denied.page';
import { LoginPageComponent } from './features/auth/login/login.page';
import { RegisterPageComponent } from './features/auth/register/register.page';
import { BuyerDashboardPageComponent } from './features/buyer/dashboard/buyer-dashboard.page';
import { ProductListPageComponent } from './features/catalog/product-list/product-list.page';
import { HomePageComponent } from './features/home/home.page';
import { NotFoundPageComponent } from './features/not-found/not-found.page';
import { SellerDashboardPageComponent } from './features/seller/dashboard/seller-dashboard.page';
import { AuthLayoutComponent } from './layouts/auth-layout/auth-layout.component';
import { BuyerLayoutComponent } from './layouts/buyer-layout/buyer-layout.component';
import { SellerLayoutComponent } from './layouts/seller-layout/seller-layout.component';

describe('App', () => {
  let httpMock: HttpTestingController;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [
        App,
        HomePageComponent,
        NotFoundPageComponent,
        AccessDeniedPageComponent,
        BuyerDashboardPageComponent,
        SellerDashboardPageComponent,
        LoginPageComponent,
        RegisterPageComponent,
        ProductListPageComponent,
        AuthLayoutComponent,
        BuyerLayoutComponent,
        SellerLayoutComponent,
      ],
      providers: [provideRouter(routes), provideHttpClient(), provideHttpClientTesting()],
    }).compileComponents();

    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.match(() => true);
  });

  it('should create the app', () => {
    const fixture = TestBed.createComponent(App);
    expect(fixture.componentInstance).toBeTruthy();
  });

  it('should render the storefront home route and skip link', async () => {
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/');

    const fixture = TestBed.createComponent(App);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    const compiled = fixture.nativeElement as HTMLElement;
    expect(compiled.querySelector('a[href="#main-content"]')?.textContent).toContain(
      'Skip to main content',
    );
    expect(compiled.querySelector('h1')?.textContent).toContain('Aurelia Commerce');
  });

  it('should redirect unauthenticated buyer/seller routes to login and enforce roles', async () => {
    const router = TestBed.inject(Router);
    const authService = TestBed.inject(AuthService);
    const fixture = TestBed.createComponent(App);

    await router.navigateByUrl('/account');
    await fixture.whenStable();
    expect(router.url).toContain('/login');

    await router.navigateByUrl('/seller');
    await fixture.whenStable();
    expect(router.url).toContain('/login');

    authService.login({ username: 'buyer1', password: 'secret' }).subscribe();
    const loginReq = httpMock.expectOne('/api/auth/login');
    loginReq.flush({
      accessToken: 'jwt-access',
      refreshToken: 'jwt-refresh',
      tokenType: 'Bearer',
      expiresInMs: 900000,
      user: {
        id: 'u-1',
        name: 'Alex',
        username: 'buyer1',
        email: null,
        userType: 'BUYER',
      },
    });

    await router.navigateByUrl('/account');
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent).toContain(
      'Welcome back, Alex',
    );

    await router.navigateByUrl('/seller');
    await fixture.whenStable();
    expect(router.url).toBe('/access-denied');
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent).toContain(
      'Access denied',
    );

    await router.navigateByUrl('/unknown-route');
    await fixture.whenStable();
    expect((fixture.nativeElement as HTMLElement).querySelector('h1')?.textContent).toContain(
      'Page not found',
    );
  });
});
