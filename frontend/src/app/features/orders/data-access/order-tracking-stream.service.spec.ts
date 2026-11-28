import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { AuthService } from '../../../core/auth/auth.service';
import { OrderSseEvent } from '../orders.models';
import { OrderTrackingStreamService, SseConnectionState } from './order-tracking-stream.service';

describe('OrderTrackingStreamService', () => {
  let service: OrderTrackingStreamService;
  let authService: AuthService;
  let httpMock: HttpTestingController;
  const originalFetch = globalThis.fetch;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });

    service = TestBed.inject(OrderTrackingStreamService);
    authService = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);

    authService.login({ username: 'buyer1', password: 'pw' }).subscribe();
    httpMock.expectOne('/api/auth/login').flush({
      accessToken: 'sse-jwt-token',
      refreshToken: 'refresh-1',
      tokenType: 'Bearer',
      expiresInMs: 900000,
      user: {
        id: 'b-1',
        name: 'Alex',
        username: 'buyer1',
        email: null,
        userType: 'BUYER',
      },
    });
  });

  afterEach(() => {
    globalThis.fetch = originalFetch;
    httpMock.verify();
  });

  it('connects with Bearer token and parses CONNECTED and ORDER_STATUS_CHANGED frames', async () => {
    const encoder = new TextEncoder();
    const sseBody = new ReadableStream<Uint8Array>({
      start(controller) {
        controller.enqueue(
          encoder.encode(
            'event: CONNECTED\ndata: {"orderId":"ord-1","message":"Live tracking connected","timestamp":"2026-01-01T00:00:00Z"}\n\n',
          ),
        );
        controller.enqueue(
          encoder.encode(
            'event: ORDER_STATUS_CHANGED\ndata: {"orderId":"ord-1","status":"CONFIRMED","message":"Order confirmed","timestamp":"2026-01-01T00:00:02Z"}\n\n',
          ),
        );
      },
    });

    const fetchSpy = vi.fn().mockResolvedValue(
      new Response(sseBody, {
        status: 200,
        headers: { 'Content-Type': 'text/event-stream' },
      }),
    );
    globalThis.fetch = fetchSpy as typeof fetch;

    const events: OrderSseEvent[] = [];
    const states: SseConnectionState[] = [];

    await new Promise<void>((resolve) => {
      const sub = service
        .streamOrderEvents('ord-1', (s) => states.push(s))
        .subscribe((evt) => {
          events.push(evt);
          if (events.length === 2) {
            sub.unsubscribe();
            resolve();
          }
        });
    });

    expect(fetchSpy).toHaveBeenCalledTimes(1);
    const [, init] = fetchSpy.mock.calls[0] as [string, RequestInit];
    expect((init.headers as Record<string, string>)['Authorization']).toBe('Bearer sse-jwt-token');
    expect(states).toContain('connected');
    expect(events.map((e) => e.event)).toEqual(['CONNECTED', 'ORDER_STATUS_CHANGED']);
    expect(events[1].status).toBe('CONFIRMED');
  });
});
