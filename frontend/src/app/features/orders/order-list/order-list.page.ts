import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { LucideArrowRight, LucidePackage, LucideRefreshCw } from '@lucide/angular';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { CurrencyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
import { DateFormatPipe } from '../../../shared/pipes/date-format.pipe';
import { StatusBadgeComponent } from '../../../shared/ui/badge/status-badge.component';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { EmptyStateComponent } from '../../../shared/ui/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../shared/ui/error-state/error-state.component';
import { PageHeaderComponent } from '../../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../../shared/ui/skeleton/skeleton.component';
import { OrderDto } from '../../checkout/checkout.models';
import { OrdersApi } from '../data-access/orders.api';

type OrderFilter = 'ALL' | 'IN_PROGRESS' | 'COMPLETED' | 'ISSUES';

const IN_PROGRESS_STATES = new Set([
  'PENDING',
  'INVENTORY_RESERVED',
  'PAYMENT_PENDING',
  'CONFIRMED',
  'PROCESSING',
  'PARTIALLY_SHIPPED',
  'SHIPPED',
  'CANCELLATION_PENDING',
  'REFUND_PENDING',
]);

@Component({
  selector: 'app-order-list-page',
  imports: [
    RouterLink,
    LucidePackage,
    LucideArrowRight,
    LucideRefreshCw,
    PageHeaderComponent,
    AppButtonComponent,
    SkeletonComponent,
    ErrorStateComponent,
    EmptyStateComponent,
    StatusBadgeComponent,
    CurrencyFormatPipe,
    DateFormatPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header
      title="Order History"
      subtitle="Review past purchases and open live status tracking."
      [breadcrumbs]="[{ label: 'Account', route: '/account' }, { label: 'Orders' }]"
    >
      <app-button variant="secondary" size="sm" [loading]="loading()" (click)="loadOrders()">
        <svg lucideRefreshCw class="h-3.5 w-3.5"></svg>
        Refresh
      </app-button>
    </app-page-header>

    <div class="mb-5 flex flex-wrap gap-2" role="group" aria-label="Filter orders by status">
      @for (tab of filterTabs; track tab.key) {
        <button
          type="button"
          (click)="activeFilter.set(tab.key)"
          [class]="filterChipClasses(tab.key)"
        >
          {{ tab.label }}
        </button>
      }
    </div>

    @if (loading() && orders().length === 0) {
      <app-skeleton shape="row" [count]="4" />
    } @else if (error(); as err) {
      <app-error-state
        title="Unable to load your orders"
        [message]="err.message"
        [correlationId]="err.correlationId"
        (retry)="loadOrders()"
      />
    } @else if (filteredOrders().length === 0) {
      <app-empty-state
        [title]="orders().length === 0 ? 'No orders yet' : 'No matching orders'"
        [description]="
          orders().length === 0
            ? 'Once you complete checkout, your orders and live fulfillment updates appear here.'
            : 'Try clearing your status filter to see all orders.'
        "
      >
        @if (orders().length === 0) {
          <a routerLink="/products">
            <app-button variant="primary" size="md">Browse Catalogue</app-button>
          </a>
        } @else {
          <app-button variant="secondary" size="sm" (click)="activeFilter.set('ALL')">
            Show All Orders
          </app-button>
        }
      </app-empty-state>
    } @else {
      <div class="space-y-4">
        @for (order of filteredOrders(); track order.id) {
          <article
            class="rounded-2xl border border-border bg-surface p-5 shadow-xs transition-colors hover:border-brand-300"
          >
            <div class="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between">
              <div class="space-y-1">
                <div class="flex flex-wrap items-center gap-2.5">
                  <span class="inline-flex items-center gap-1.5 font-mono text-xs text-ink-muted">
                    <svg lucidePackage class="h-3.5 w-3.5 text-brand-700"></svg>
                    Order #{{ order.id.slice(0, 8) }}
                  </span>
                  <app-status-badge [status]="order.status" />
                </div>
                <p class="text-xs text-ink-muted">
                  Placed {{ order.createdAt | dateFormat: 'medium' }} · {{ order.items.length }}
                  {{ order.items.length === 1 ? 'line item' : 'line items' }}
                </p>
              </div>

              <div class="flex flex-wrap items-center gap-4 sm:justify-end">
                <div class="text-left sm:text-right">
                  <p class="text-xs text-ink-muted">Total</p>
                  <p class="text-base font-bold text-ink">
                    {{ order.totalAmount | currencyFormat }}
                  </p>
                </div>

                <a [routerLink]="['/account/orders', order.id]">
                  <app-button variant="secondary" size="sm">
                    Track Order
                    <svg lucideArrowRight class="h-3.5 w-3.5"></svg>
                  </app-button>
                </a>
              </div>
            </div>

            @if (order.items.length > 0) {
              <div class="mt-4 border-t border-border pt-3">
                <ul class="flex flex-wrap gap-2 text-xs text-ink-muted">
                  @for (item of order.items; track item.id) {
                    <li class="rounded-md bg-surface-subtle px-2.5 py-1">
                      {{ item.quantity }}× {{ item.productName }}
                    </li>
                  }
                </ul>
              </div>
            }
          </article>
        }
      </div>
    }
  `,
})
export class OrderListPageComponent implements OnInit {
  private readonly ordersApi = inject(OrdersApi);

  protected readonly orders = signal<OrderDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly activeFilter = signal<OrderFilter>('ALL');

  protected readonly filterTabs: { key: OrderFilter; label: string }[] = [
    { key: 'ALL', label: 'All Orders' },
    { key: 'IN_PROGRESS', label: 'In Progress' },
    { key: 'COMPLETED', label: 'Delivered' },
    { key: 'ISSUES', label: 'Cancelled / Failed' },
  ];

  protected readonly filteredOrders = computed(() => {
    const filter = this.activeFilter();
    const list = this.orders();

    switch (filter) {
      case 'IN_PROGRESS':
        return list.filter((o) => IN_PROGRESS_STATES.has(o.status));
      case 'COMPLETED':
        return list.filter((o) => o.status === 'DELIVERED');
      case 'ISSUES':
        return list.filter((o) =>
          ['CANCELLED', 'REFUNDED', 'FAILED', 'REJECTED'].includes(o.status),
        );
      default:
        return list;
    }
  });

  ngOnInit(): void {
    this.loadOrders();
  }

  loadOrders(): void {
    this.loading.set(true);
    this.error.set(null);

    this.ordersApi.getOrders().subscribe({
      next: (orders) => {
        this.orders.set(orders);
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
                message: 'Failed to load orders from the order service.',
                isNetworkError: false,
              },
        );
      },
    });
  }

  protected filterChipClasses(key: OrderFilter): string {
    const active = this.activeFilter() === key;
    return active
      ? 'rounded-full border border-brand-600 bg-brand-50 px-3.5 py-1.5 text-xs font-semibold text-brand-700'
      : 'rounded-full border border-border bg-surface px-3.5 py-1.5 text-xs font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink';
  }
}
