import { Injectable, inject } from '@angular/core';
import { Observable, firstValueFrom } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { API_BASE_URL, resolveApiUrl } from '../../../core/http/api-url.token';
import { OrderStatus } from '../../../shared/models/status-maps';
import { OrderSseEvent } from '../orders.models';

export type SseConnectionState = 'connecting' | 'connected' | 'reconnecting' | 'disconnected';

interface RawSsePayload {
  orderId?: string;
  status?: OrderStatus;
  message?: string;
  timestamp?: string;
}

@Injectable({ providedIn: 'root' })
export class OrderTrackingStreamService {
  private readonly apiBaseUrl = inject(API_BASE_URL);
  private readonly authService = inject(AuthService);

  /**
   * Connects to GET /api/orders/{orderId}/events using fetch + ReadableStream so
   * the Bearer token can be attached (native EventSource cannot send custom headers).
   */
  streamOrderEvents(
    orderId: string,
    onStateChange?: (state: SseConnectionState) => void,
  ): Observable<OrderSseEvent> {
    return new Observable<OrderSseEvent>((subscriber) => {
      const controller = new AbortController();
      let closed = false;
      let reconnectAttempt = 0;

      const connect = async (): Promise<void> => {
        while (!closed && !controller.signal.aborted) {
          onStateChange?.(reconnectAttempt === 0 ? 'connecting' : 'reconnecting');

          const url = resolveApiUrl(
            this.apiBaseUrl,
            `/api/orders/${encodeURIComponent(orderId)}/events`,
          );

          try {
            let token = this.authService.accessToken();
            const response = await globalThis.fetch(url, {
              method: 'GET',
              headers: {
                Accept: 'text/event-stream',
                'Cache-Control': 'no-cache',
                ...(token ? { Authorization: `Bearer ${token}` } : {}),
              },
              signal: controller.signal,
            });

            if (response.status === 401 && !closed) {
              token = await firstValueFrom(this.authService.refreshAccessToken());
              const retryResponse = await globalThis.fetch(url, {
                method: 'GET',
                headers: {
                  Accept: 'text/event-stream',
                  'Cache-Control': 'no-cache',
                  Authorization: `Bearer ${token}`,
                },
                signal: controller.signal,
              });

              if (!retryResponse.ok || !retryResponse.body) {
                throw new Error(`SSE stream failed with HTTP ${retryResponse.status}`);
              }

              reconnectAttempt = 0;
              onStateChange?.('connected');
              await this.consumeStream(retryResponse.body, orderId, (evt) => subscriber.next(evt));
            } else {
              if (!response.ok || !response.body) {
                throw new Error(`SSE stream failed with HTTP ${response.status}`);
              }

              reconnectAttempt = 0;
              onStateChange?.('connected');
              await this.consumeStream(response.body, orderId, (evt) => subscriber.next(evt));
            }
          } catch (err: unknown) {
            if (closed || controller.signal.aborted) {
              break;
            }
            onStateChange?.('reconnecting');
            reconnectAttempt += 1;
            const delayMs = Math.min(3000 * 2 ** (reconnectAttempt - 1), 30000);
            if (reconnectAttempt > 6) {
              onStateChange?.('disconnected');
              subscriber.error(err);
              return;
            }
            await this.delay(delayMs, controller.signal);
          }
        }
      };

      void connect();

      return () => {
        closed = true;
        controller.abort();
        onStateChange?.('disconnected');
      };
    });
  }

  private async consumeStream(
    body: ReadableStream<Uint8Array>,
    fallbackOrderId: string,
    emit: (event: OrderSseEvent) => void,
  ): Promise<void> {
    const reader = body.getReader();
    const decoder = new TextDecoder();
    let buffer = '';

    try {
      while (true) {
        const { done, value } = await reader.read();
        if (done) {
          break;
        }
        buffer += decoder.decode(value, { stream: true }).replace(/\r\n/g, '\n');

        let boundary = buffer.indexOf('\n\n');
        while (boundary !== -1) {
          const rawFrame = buffer.slice(0, boundary);
          buffer = buffer.slice(boundary + 2);
          const parsed = this.parseSseFrame(rawFrame, fallbackOrderId);
          if (parsed) {
            emit(parsed);
          }
          boundary = buffer.indexOf('\n\n');
        }
      }
    } finally {
      reader.releaseLock();
    }
  }

  private parseSseFrame(frame: string, fallbackOrderId: string): OrderSseEvent | null {
    const lines = frame.split('\n');
    let eventName = 'message';
    const dataLines: string[] = [];

    for (const line of lines) {
      if (!line || line.startsWith(':')) {
        continue;
      }
      if (line.startsWith('event:')) {
        eventName = line.slice(6).trim();
      } else if (line.startsWith('data:')) {
        dataLines.push(line.slice(5).trim());
      }
    }

    if (dataLines.length === 0) {
      return null;
    }

    const rawData = dataLines.join('\n');
    try {
      const payload = JSON.parse(rawData) as RawSsePayload;
      const normalizedEvent: OrderSseEvent['event'] =
        eventName === 'CONNECTED' ? 'CONNECTED' : 'ORDER_STATUS_CHANGED';

      return {
        event: normalizedEvent,
        orderId: payload.orderId ?? fallbackOrderId,
        status: payload.status,
        message: payload.message ?? '',
        timestamp: payload.timestamp ?? new Date().toISOString(),
      };
    } catch {
      return null;
    }
  }

  private delay(ms: number, signal: AbortSignal): Promise<void> {
    return new Promise((resolve) => {
      if (signal.aborted) {
        resolve();
        return;
      }
      const timer = globalThis.setTimeout(() => {
        signal.removeEventListener('abort', onAbort);
        resolve();
      }, ms);

      const onAbort = (): void => {
        globalThis.clearTimeout(timer);
        resolve();
      };

      signal.addEventListener('abort', onAbort, { once: true });
    });
  }
}
