import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL, resolveApiUrl } from '../../../core/http/api-url.token';
import { CreateOrderRequest, OrderDto } from '../checkout.models';

@Injectable({ providedIn: 'root' })
export class CheckoutApi {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  createOrder(request: CreateOrderRequest, idempotencyKey: string): Observable<OrderDto> {
    const headers = new HttpHeaders({
      'Idempotency-Key': idempotencyKey,
    });

    return this.http.post<OrderDto>(resolveApiUrl(this.apiBaseUrl, '/api/orders'), request, {
      headers,
    });
  }
}
