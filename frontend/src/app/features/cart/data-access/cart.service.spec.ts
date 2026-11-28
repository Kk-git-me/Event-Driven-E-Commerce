import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { CartService } from './cart.service';

describe('CartService', () => {
  let cartService: CartService;
  let authService: AuthService;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });

    cartService = TestBed.inject(CartService);
    authService = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);

    authService.login({ username: 'buyer', password: 'pw' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      accessToken: 'jwt',
      refreshToken: 'ref',
      tokenType: 'Bearer',
      expiresInMs: 900000,
      user: {
        id: 'buyer-1',
        name: 'Alex',
        username: 'buyer',
        email: null,
        userType: 'BUYER',
      },
    });
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('adds items, hydrates product metadata, and calculates itemCount + estimatedSubtotal', () => {
    let hydratedCount = 0;
    cartService.addItem('prod-1', 2).subscribe((items) => {
      hydratedCount = items.length;
    });

    const addReq = httpMock.expectOne('/api/cart/items');
    expect(addReq.request.method).toBe('POST');
    expect(addReq.request.body).toEqual({ productId: 'prod-1', quantity: 2 });
    addReq.flush({
      buyerId: 'buyer-1',
      items: {
        'prod-1': { productId: 'prod-1', quantity: 2, addedAt: '2026-01-01T00:00:00Z' },
      },
      updatedAt: '2026-01-01T00:00:00Z',
    });

    const prodReq = httpMock.expectOne('/api/products/prod-1');
    prodReq.flush({
      id: 'prod-1',
      sellerId: 'seller-1',
      categoryId: 'cat-1',
      categoryName: 'Electronics',
      name: 'Studio Headphones',
      description: 'Wireless ANC',
      price: 150,
      status: 'ACTIVE',
      imageKeys: [],
      createdAt: '2026-01-01T00:00:00Z',
    });

    const invReq = httpMock.expectOne('/api/inventory/prod-1');
    invReq.flush({
      id: 'inv-1',
      productId: 'prod-1',
      availableQuantity: 10,
      reservedQuantity: 0,
      updatedAt: '2026-01-01T00:00:00Z',
    });

    expect(hydratedCount).toBe(1);
    expect(cartService.itemCount()).toBe(2);
    expect(cartService.estimatedSubtotal()).toBe(300);
  });
});
