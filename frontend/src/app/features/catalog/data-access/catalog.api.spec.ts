import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { CatalogApi } from './catalog.api';

describe('CatalogApi', () => {
  let api: CatalogApi;
  let httpMock: HttpTestingController;
  let authService: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });

    api = TestBed.inject(CatalogApi);
    httpMock = TestBed.inject(HttpTestingController);
    authService = TestBed.inject(AuthService);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('requests paginated and sorted products', () => {
    api.getProducts(1, 12, 'price,asc').subscribe();
    const req = httpMock.expectOne(
      (r) =>
        r.url === '/api/products' &&
        r.params.get('page') === '1' &&
        r.params.get('sort') === 'price,asc',
    );
    expect(req.request.method).toBe('GET');
    req.flush({ content: [], page: { totalElements: 0, totalPages: 0, number: 1, size: 12 } });
  });

  it('skips protected inventory lookup when unauthenticated and fetches when authenticated', () => {
    let result: unknown = 'unset';
    api.getInventoryIfAuthenticated('prod-1').subscribe((inv) => (result = inv));
    httpMock.expectNone('/api/inventory/prod-1');
    expect(result).toBeNull();

    authService.login({ username: 'buyer', password: 'pw' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      accessToken: 'jwt',
      refreshToken: 'ref',
      tokenType: 'Bearer',
      expiresInMs: 900000,
      user: {
        id: 'u1',
        name: 'Buyer',
        username: 'buyer',
        email: null,
        userType: 'BUYER',
      },
    });

    api.getInventoryIfAuthenticated('prod-1').subscribe((inv) => (result = inv));
    const invReq = httpMock.expectOne('/api/inventory/prod-1');
    invReq.flush({
      id: 'inv-1',
      productId: 'prod-1',
      availableQuantity: 7,
      reservedQuantity: 1,
      updatedAt: '2026-01-01T00:00:00Z',
    });

    expect(result).toMatchObject({ availableQuantity: 7 });
  });
});
