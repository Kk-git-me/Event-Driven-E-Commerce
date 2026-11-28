import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CheckoutApi } from './checkout.api';

describe('CheckoutApi', () => {
  let api: CheckoutApi;
  let httpMock: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });

    api = TestBed.inject(CheckoutApi);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
  });

  it('submits POST /api/orders with the Idempotency-Key header', () => {
    let createdOrderId: string | undefined;
    api
      .createOrder(
        {
          items: [
            {
              productId: 'p-1',
              sellerId: 's-1',
              productName: 'Mechanical Keyboard',
              unitPrice: 129.99,
              quantity: 1,
            },
          ],
        },
        'idem-1234',
      )
      .subscribe((order) => (createdOrderId = order.id));

    const req = httpMock.expectOne('/api/orders');
    expect(req.request.method).toBe('POST');
    expect(req.request.headers.get('Idempotency-Key')).toBe('idem-1234');
    req.flush({
      id: 'ord-1',
      buyerId: 'b-1',
      totalAmount: 129.99,
      status: 'PENDING',
      idempotencyKey: 'idem-1234',
      items: [],
      fulfillments: [],
      createdAt: '2026-01-01T00:00:00Z',
    });

    expect(createdOrderId).toBe('ord-1');
  });
});
