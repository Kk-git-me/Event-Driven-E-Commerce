import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  LucideArrowRight,
  LucideClipboardList,
  LucideShoppingBag,
  LucideShoppingCart,
} from '@lucide/angular';
import { AuthService } from '../../../core/auth/auth.service';
import { CurrencyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
import { DateFormatPipe } from '../../../shared/pipes/date-format.pipe';
import { StatusBadgeComponent } from '../../../shared/ui/badge/status-badge.component';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { EmptyStateComponent } from '../../../shared/ui/empty-state/empty-state.component';
import { PageHeaderComponent } from '../../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../../shared/ui/skeleton/skeleton.component';
import { CartService } from '../../cart/data-access/cart.service';
import { OrderDto } from '../../checkout/checkout.models';
import { OrdersApi } from '../../orders/data-access/orders.api';

@Component({
  selector: 'app-buyer-dashboard-page',
  imports: [
    RouterLink,
    LucideShoppingCart,
    LucideClipboardList,
    LucideShoppingBag,
    LucideArrowRight,
    PageHeaderComponent,
    AppButtonComponent,
    StatusBadgeComponent,
    SkeletonComponent,
    EmptyStateComponent,
    CurrencyFormatPipe,
    DateFormatPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header
      [title]="'Welcome back, ' + displayName()"
      subtitle="Manage your shopping bag, place orders, and follow live fulfillment updates."
      [breadcrumbs]="[{ label: 'Account' }]"
    >
      <a routerLink="/products">
        <app-button variant="primary" size="sm">
          <svg lucideShoppingBag class="h-3.5 w-3.5"></svg>
          Shop Catalogue
        </app-button>
      </a>
    </app-page-header>

    <section aria-label="Account summary" class="grid gap-4 sm:grid-cols-3">
      <div class="rounded-2xl border border-border bg-surface p-5 shadow-xs">
        <div class="flex items-center justify-between text-ink-muted">
          <span class="text-xs font-semibold uppercase tracking-wide">Items in Cart</span>
          <svg lucideShoppingCart class="h-4 w-4 text-brand-700"></svg>
        </div>
        <p class="mt-2 text-2xl font-bold text-ink">{{ cartService.itemCount() }}</p>
        <a
          routerLink="/cart"
          class="mt-3 inline-flex items-center gap-1 text-xs font-medium text-brand-700 hover:underline"
        >
          View cart <svg lucideArrowRight class="h-3 w-3"></svg>
        </a>
      </div>

      <div class="rounded-2xl border border-border bg-surface p-5 shadow-xs">
        <div class="flex items-center justify-between text-ink-muted">
          <span class="text-xs font-semibold uppercase tracking-wide">Total Orders</span>
          <svg lucideClipboardList class="h-4 w-4 text-brand-700"></svg>
        </div>
        <p class="mt-2 text-2xl font-bold text-ink">{{ orders().length }}</p>
        <a
          routerLink="/account/orders"
          class="mt-3 inline-flex items-center gap-1 text-xs font-medium text-brand-700 hover:underline"
        >
          View history <svg lucideArrowRight class="h-3 w-3"></svg>
        </a>
      </div>

      <div class="rounded-2xl border border-border bg-surface p-5 shadow-xs">
        <div class="flex items-center justify-between text-ink-muted">
          <span class="text-xs font-semibold uppercase tracking-wide">In-Flight Orders</span>
          <svg lucideShoppingBag class="h-4 w-4 text-brand-700"></svg>
        </div>
        <p class="mt-2 text-2xl font-bold text-ink">{{ activeOrdersCount() }}</p>
        <p class="mt-3 text-xs text-ink-muted">Real-time SSE tracking enabled</p>
      </div>
    </section>

    <section aria-label="Recent orders" class="mt-8">
      <div class="mb-4 flex items-center justify-between">
        <h2 class="text-lg font-semibold text-ink">Recent Orders</h2>
        <a routerLink="/account/orders" class="text-xs font-medium text-brand-700 hover:underline">
          View all orders
        </a>
      </div>

      @if (loadingOrders()) {
        <app-skeleton shape="row" [count]="3" />
      } @else if (recentOrders().length === 0) {
        <app-empty-state
          title="No orders placed yet"
          description="Browse active seller listings and complete checkout to track your first order."
        >
          <a routerLink="/products">
            <app-button variant="secondary" size="sm">Explore Products</app-button>
          </a>
        </app-empty-state>
      } @else {
        <div class="space-y-3">
          @for (order of recentOrders(); track order.id) {
            <a
              [routerLink]="['/account/orders', order.id]"
              class="flex flex-col justify-between gap-3 rounded-xl border border-border bg-surface p-4 transition-colors hover:border-brand-300 sm:flex-row sm:items-center"
            >
              <div>
                <div class="flex items-center gap-2.5">
                  <span class="font-mono text-xs font-medium text-ink">
                    #{{ order.id.slice(0, 8) }}
                  </span>
                  <app-status-badge [status]="order.status" />
                </div>
                <p class="mt-1 text-xs text-ink-muted">
                  {{ order.createdAt | dateFormat: 'medium' }} · {{ order.items.length }} items
                </p>
              </div>
              <div class="flex items-center gap-3">
                <span class="text-sm font-bold text-ink">{{
                  order.totalAmount | currencyFormat
                }}</span>
                <svg lucideArrowRight class="h-4 w-4 text-ink-subtle"></svg>
              </div>
            </a>
          }
        </div>
      }
    </section>
  `,
})
export class BuyerDashboardPageComponent implements OnInit {
  protected readonly authService = inject(AuthService);
  protected readonly cartService = inject(CartService);
  private readonly ordersApi = inject(OrdersApi);

  protected readonly orders = signal<OrderDto[]>([]);
  protected readonly loadingOrders = signal(true);

  protected readonly displayName = computed(
    () =>
      this.authService.currentUser()?.name ?? this.authService.currentUser()?.username ?? 'Buyer',
  );

  protected readonly recentOrders = computed(() => this.orders().slice(0, 3));

  protected readonly activeOrdersCount = computed(
    () =>
      this.orders().filter(
        (o) => !['DELIVERED', 'CANCELLED', 'REFUNDED', 'FAILED', 'REJECTED'].includes(o.status),
      ).length,
  );

  ngOnInit(): void {
    this.cartService.loadCart().subscribe({ error: () => undefined });
    this.ordersApi.getOrders().subscribe({
      next: (orders) => {
        this.orders.set(orders);
        this.loadingOrders.set(false);
      },
      error: () => {
        this.loadingOrders.set(false);
      },
    });
  }
}
