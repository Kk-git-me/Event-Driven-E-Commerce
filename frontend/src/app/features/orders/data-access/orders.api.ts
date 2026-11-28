import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { API_BASE_URL, resolveApiUrl } from '../../../core/http/api-url.token';
import { OrderDto } from '../../checkout/checkout.models';
import { OrderTrackingDto } from '../orders.models';

@Injectable({ providedIn: 'root' })
export class OrdersApi {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  getOrders(): Observable<OrderDto[]> {
    return this.http.get<OrderDto[]>(resolveApiUrl(this.apiBaseUrl, '/api/orders'));
  }

  getOrderById(orderId: string): Observable<OrderDto> {
    return this.http.get<OrderDto>(
      resolveApiUrl(this.apiBaseUrl, `/api/orders/${encodeURIComponent(orderId)}`),
    );
  }

  getOrderTracking(orderId: string): Observable<OrderTrackingDto> {
    return this.http.get<OrderTrackingDto>(
      resolveApiUrl(this.apiBaseUrl, `/api/orders/${encodeURIComponent(orderId)}/tracking`),
    );
  }
}
