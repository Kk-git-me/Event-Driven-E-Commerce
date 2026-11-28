import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import {
  LucideArrowLeft,
  LucideClock,
  LucidePackageCheck,
  LucideRadio,
  LucideRefreshCw,
} from '@lucide/angular';
import { EMPTY, Subscription, catchError, forkJoin, interval, switchMap } from 'rxjs';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { CurrencyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
import { DateFormatPipe } from '../../../shared/pipes/date-format.pipe';
import { OrderStatus } from '../../../shared/models/status-maps';
import { StatusBadgeComponent } from '../../../shared/ui/badge/status-badge.component';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { ErrorStateComponent } from '../../../shared/ui/error-state/error-state.component';
import { PageHeaderComponent } from '../../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../../shared/ui/skeleton/skeleton.component';
import { OrderDto } from '../../checkout/checkout.models';
import {
  OrderTrackingStreamService,
  SseConnectionState,
} from '../data-access/order-tracking-stream.service';
import { OrdersApi } from '../data-access/orders.api';
import { OrderTrackingDto } from '../orders.models';

const TERMINAL_ORDER_STATUSES: ReadonlySet<OrderStatus> = new Set([
  'DELIVERED',
  'CANCELLED',
  'REFUNDED',
  'FAILED',
  'REJECTED',
]);

@Component({
  selector: 'app-order-detail-page',
  imports: [
    RouterLink,
    LucideArrowLeft,
    LucideRefreshCw,
    LucideRadio,
    LucideClock,
    LucidePackageCheck,
    PageHeaderComponent,
    AppButtonComponent,
    StatusBadgeComponent,
    SkeletonComponent,
    ErrorStateComponent,
    CurrencyFormatPipe,
    DateFormatPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header
      [title]="pageTitle()"
      [subtitle]="order() ? 'Placed ' + (order()!.createdAt | dateFormat: 'medium') : undefined"
      [breadcrumbs]="[
        { label: 'Account', route: '/account' },
        { label: 'Orders', route: '/account/orders' },
        { label: 'Order Details' },
      ]"
    >
      <a routerLink="/account/orders">
        <app-button variant="secondary" size="sm">
          <svg lucideArrowLeft class="h-3.5 w-3.5"></svg>
          All Orders
        </app-button>
      </a>
      <app-button variant="secondary" size="sm" [loading]="loading()" (click)="loadOrderData()">
        <svg lucideRefreshCw class="h-3.5 w-3.5"></svg>
        Refresh
      </app-button>
    </app-page-header>

    @if (loading() && !order()) {
      <div class="space-y-4">
        <app-skeleton shape="row" [count]="3" />
      </div>
    } @else if (error(); as err) {
      <app-error-state
        title="Unable to load order details"
        [message]="err.message"
        [correlationId]="err.correlationId"
        (retry)="loadOrderData()"
      />
    } @else if (order(); as ord) {
      <div class="space-y-6">
        <section
          aria-label="Order status overview"
          class="flex flex-col gap-4 rounded-2xl border border-border bg-surface p-6 shadow-xs sm:flex-row sm:items-center sm:justify-between"
        >
          <div class="space-y-1.5">
            <div class="flex flex-wrap items-center gap-3">
              <h2 class="text-base font-semibold text-ink">Current Status</h2>
              <app-status-badge [status]="currentStatus()" />
            </div>
            <p class="font-mono text-xs text-ink-muted">Order ID: {{ ord.id }}</p>
            @if (lastLiveMessage()) {
              <p class="text-xs text-brand-700">{{ lastLiveMessage() }}</p>
            }
          </div>

          <div class="flex flex-col items-start gap-2 sm:items-end">
            <div
              class="inline-flex items-center gap-2 rounded-full border border-border bg-surface-subtle px-3 py-1 text-xs font-medium text-ink-muted"
            >
              <svg lucideRadio class="h-3.5 w-3.5" [class]="streamIndicatorClass()"></svg>
              <span>{{ streamLabel() }}</span>
            </div>
            <p class="text-lg font-bold text-ink">{{ ord.totalAmount | currencyFormat }}</p>
          </div>
        </section>

        <div class="grid gap-6 lg:grid-cols-3">
          <section
            aria-label="Order tracking timeline"
            class="rounded-2xl border border-border bg-surface p-6 shadow-xs lg:col-span-2"
          >
            <div class="mb-4 flex items-center justify-between">
              <h2 class="flex items-center gap-2 text-base font-semibold text-ink">
                <svg lucideClock class="h-4 w-4 text-brand-700"></svg>
                Order Timeline
              </h2>
              <span class="text-xs text-ink-muted">
                {{ timeline().length }} {{ timeline().length === 1 ? 'event' : 'events' }}
              </span>
            </div>

            @if (timeline().length === 0) {
              <p class="text-sm text-ink-muted">
                Waiting for the first state transition from the order orchestrator.
              </p>
            } @else {
              <ol class="relative space-y-5 border-l border-border pl-6">
                @for (entry of timeline(); track entry.timestamp + '-' + entry.toStatus) {
                  <li class="relative">
                    <span
                      class="absolute -left-[29px] top-1 flex h-3 w-3 rounded-full border-2 border-surface bg-brand-600"
                      aria-hidden="true"
                    ></span>
                    <div class="flex flex-wrap items-center justify-between gap-2">
                      <div class="flex flex-wrap items-center gap-2">
                        <app-status-badge [status]="entry.toStatus" />
                        @if (entry.fromStatus) {
                          <span class="text-xs text-ink-subtle">from {{ entry.fromStatus }}</span>
                        }
                      </div>
                      <time class="text-xs text-ink-muted">
                        {{ entry.timestamp | dateFormat: 'medium' }}
                      </time>
                    </div>
                    @if (entry.reason) {
                      <p class="mt-1 text-sm text-ink-muted">{{ entry.reason }}</p>
                    }
                  </li>
                }
              </ol>
            }
          </section>

          <section
            aria-label="Seller fulfillments"
            class="rounded-2xl border border-border bg-surface p-6 shadow-xs"
          >
            <h2 class="mb-4 flex items-center gap-2 text-base font-semibold text-ink">
              <svg lucidePackageCheck class="h-4 w-4 text-brand-700"></svg>
              Seller Fulfillments
            </h2>

            @if (ord.fulfillments.length === 0) {
              <p class="text-sm text-ink-muted">
                Fulfillment records appear once the order progresses to seller allocation.
              </p>
            } @else {
              <ul class="space-y-3">
                @for (fulfillment of ord.fulfillments; track fulfillment.id) {
                  <li class="rounded-xl border border-border bg-surface-muted p-3">
                    <div class="flex items-center justify-between gap-2">
                      <span class="font-mono text-xs text-ink">
                        #{{ fulfillment.id.slice(0, 8) }}
                      </span>
                      <app-status-badge [status]="fulfillment.status" />
                    </div>
                    <p class="mt-1 font-mono text-[11px] text-ink-subtle">
                      Seller {{ fulfillment.sellerId.slice(0, 8) }}
                    </p>
                  </li>
                }
              </ul>
            }
          </section>
        </div>

        <section
          aria-label="Order line items"
          class="overflow-hidden rounded-2xl border border-border bg-surface shadow-xs"
        >
          <div class="border-b border-border px-6 py-4">
            <h2 class="text-base font-semibold text-ink">Items Ordered</h2>
          </div>

          <div class="overflow-x-auto">
            <table class="min-w-full divide-y divide-border text-sm">
              <thead class="bg-surface-subtle text-left text-xs font-semibold text-ink-muted">
                <tr>
                  <th scope="col" class="px-6 py-3">Product</th>
                  <th scope="col" class="px-6 py-3 text-right">Unit Price</th>
                  <th scope="col" class="px-6 py-3 text-right">Qty</th>
                  <th scope="col" class="px-6 py-3 text-right">Line Total</th>
                </tr>
              </thead>
              <tbody class="divide-y divide-border">
                @for (item of ord.items; track item.id) {
                  <tr>
                    <td class="px-6 py-4">
                      <p class="font-medium text-ink">{{ item.productName }}</p>
                      <p class="font-mono text-xs text-ink-subtle">
                        Product {{ item.productId.slice(0, 8) }}
                      </p>
                    </td>
                    <td class="px-6 py-4 text-right text-ink-muted">
                      {{ item.unitPrice | currencyFormat }}
                    </td>
                    <td class="px-6 py-4 text-right text-ink">{{ item.quantity }}</td>
                    <td class="px-6 py-4 text-right font-semibold text-ink">
                      {{ item.unitPrice * item.quantity | currencyFormat }}
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </section>
      </div>
    }
  `,
})
export class OrderDetailPageComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly ordersApi = inject(OrdersApi);
  private readonly streamService = inject(OrderTrackingStreamService);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly order = signal<OrderDto | null>(null);
  protected readonly tracking = signal<OrderTrackingDto | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly streamState = signal<SseConnectionState>('disconnected');
  protected readonly lastLiveMessage = signal<string | null>(null);

  private orderId = '';
  private sseSubscription: Subscription | null = null;

  protected readonly pageTitle = computed(() =>
    this.orderId ? `Order #${this.orderId.slice(0, 8)}` : 'Order Details',
  );

  protected readonly currentStatus = computed<OrderStatus>(
    () => this.tracking()?.currentStatus ?? this.order()?.status ?? 'PENDING',
  );

  protected readonly timeline = computed(() => this.tracking()?.timeline ?? []);

  protected readonly isTerminal = computed(() => TERMINAL_ORDER_STATUSES.has(this.currentStatus()));

  protected readonly streamLabel = computed(() => {
    if (this.isTerminal()) {
      return 'Order closed';
    }
    switch (this.streamState()) {
      case 'connected':
        return 'Live updates active (SSE)';
      case 'connecting':
        return 'Connecting live stream...';
      case 'reconnecting':
        return 'Reconnecting · Polling active';
      default:
        return 'Polling fallback active';
    }
  });

  protected readonly streamIndicatorClass = computed(() => {
    if (this.isTerminal()) {
      return 'text-ink-subtle';
    }
    switch (this.streamState()) {
      case 'connected':
        return 'text-success-600';
      case 'connecting':
      case 'reconnecting':
        return 'text-warning-600';
      default:
        return 'text-ink-subtle';
    }
  });

  ngOnInit(): void {
    this.route.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const id = params.get('orderId') ?? '';
      if (!id || id === this.orderId) {
        return;
      }
      this.orderId = id;
      this.loadOrderData();
      this.startLiveTracking();
    });

    // Polling fallback only runs when stream is not actively connected and order is still in flight
    interval(10000)
      .pipe(
        takeUntilDestroyed(this.destroyRef),
        switchMap(() => {
          if (!this.orderId || this.isTerminal() || this.streamState() === 'connected') {
            return EMPTY;
          }
          return forkJoin({
            order: this.ordersApi.getOrderById(this.orderId),
            tracking: this.ordersApi.getOrderTracking(this.orderId),
          }).pipe(catchError(() => EMPTY));
        }),
      )
      .subscribe(({ order, tracking }) => {
        this.order.set(order);
        this.tracking.set(tracking);
      });

    this.destroyRef.onDestroy(() => {
      this.sseSubscription?.unsubscribe();
    });
  }

  loadOrderData(): void {
    if (!this.orderId) {
      return;
    }

    this.loading.set(true);
    this.error.set(null);

    forkJoin({
      order: this.ordersApi.getOrderById(this.orderId),
      tracking: this.ordersApi.getOrderTracking(this.orderId),
    }).subscribe({
      next: ({ order, tracking }) => {
        this.order.set(order);
        this.tracking.set(tracking);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.error.set(
          err instanceof ApiErrorException
            ? err.apiError
            : {
                status: 500,
                errorCode: 'LOAD_ERROR',
                message: 'Could not load order tracking information.',
                isNetworkError: false,
              },
        );
      },
    });
  }

  private startLiveTracking(): void {
    this.sseSubscription?.unsubscribe();
    this.sseSubscription = this.streamService
      .streamOrderEvents(this.orderId, (state) => this.streamState.set(state))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (event) => {
          if (event.message) {
            this.lastLiveMessage.set(event.message);
          }
          if (event.event === 'ORDER_STATUS_CHANGED') {
            this.loadOrderData();
          }
        },
        error: () => {
          // Graceful fallback: 10s polling remains active while isTerminal() is false
          this.streamState.set('disconnected');
        },
      });
  }
}
