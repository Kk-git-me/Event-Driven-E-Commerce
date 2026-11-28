import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import {
  LucideArrowLeft,
  LucideCircleAlert,
  LucideCreditCard,
  LucideShieldCheck,
} from '@lucide/angular';
import { catchError, switchMap } from 'rxjs';
import { ApiError, ApiErrorException } from '../../core/http/api-error.models';
import { CurrencyFormatPipe } from '../../shared/pipes/currency-format.pipe';
import { AppButtonComponent } from '../../shared/ui/button/button.component';
import { EmptyStateComponent } from '../../shared/ui/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../shared/ui/error-state/error-state.component';
import { PageHeaderComponent } from '../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../shared/ui/skeleton/skeleton.component';
import { ToastService } from '../../shared/ui/toast/toast.service';
import { CartService } from '../cart/data-access/cart.service';
import { CreateOrderItemPayload } from './checkout.models';
import { CheckoutApi } from './data-access/checkout.api';

function generateIdempotencyKey(): string {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return globalThis.crypto.randomUUID();
  }
  return `order-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

@Component({
  selector: 'app-checkout-page',
  imports: [
    RouterLink,
    LucideArrowLeft,
    LucideCreditCard,
    LucideShieldCheck,
    LucideCircleAlert,
    PageHeaderComponent,
    AppButtonComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    CurrencyFormatPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="mx-auto max-w-5xl px-4 py-8 sm:px-6 lg:px-8">
      <app-page-header
        title="Checkout"
        subtitle="Items and prices are revalidated from Product Service prior to Saga initiation."
        [breadcrumbs]="[
          { label: 'Storefront', route: '/' },
          { label: 'Cart', route: '/cart' },
          { label: 'Checkout' },
        ]"
      />

      @if (cartService.loading()) {
        <app-skeleton shape="row" [count]="3" />
      } @else if (cartService.error()) {
        <app-error-state
          title="Could not revalidate cart"
          [message]="cartService.error()!.message"
          [correlationId]="cartService.error()!.correlationId"
          (retry)="revalidateCart()"
        />
      } @else if (cartService.hydratedItems().length === 0) {
        <app-empty-state
          title="Nothing to check out"
          description="Your cart is empty. Add products before placing an order."
        >
          <a
            routerLink="/products"
            class="inline-flex items-center gap-2 rounded-lg bg-brand-600 px-4 py-2 text-sm font-medium text-white hover:bg-brand-700"
          >
            Browse Catalogue
          </a>
        </app-empty-state>
      } @else {
        <div class="grid gap-8 lg:grid-cols-[1fr_360px]">
          <div class="space-y-6">
            @if (submitError()) {
              <div
                role="alert"
                class="flex items-start gap-2.5 rounded-xl border border-danger-200 bg-danger-50 p-4 text-sm text-danger-700"
              >
                <svg lucideCircleAlert class="mt-0.5 h-5 w-5 shrink-0 text-danger-600"></svg>
                <div>
                  <p class="font-semibold">Checkout failed</p>
                  <p class="mt-0.5">{{ submitError()?.message }}</p>
                </div>
              </div>
            }

            <section class="rounded-2xl border border-border bg-surface p-6 shadow-xs">
              <h2 class="text-base font-semibold text-ink">Order Items</h2>
              <ul class="mt-4 divide-y divide-border">
                @for (item of cartService.hydratedItems(); track item.productId) {
                  <li class="flex items-start justify-between gap-4 py-3.5 text-sm">
                    <div class="min-w-0">
                      <p class="font-medium text-ink">
                        {{ item.product?.name ?? 'Product ' + item.productId }}
                      </p>
                      <p class="mt-0.5 text-xs text-ink-muted">
                        Quantity: {{ item.quantity }}
                        @if (item.product) {
                          <span> &middot; {{ item.product.price | currencyFormat }} each</span>
                        }
                      </p>
                      @if (item.unavailableReason) {
                        <p role="alert" class="mt-1 text-xs font-medium text-danger-600">
                          {{ item.unavailableReason }}
                        </p>
                      }
                    </div>
                    <span class="font-semibold text-ink">
                      @if (item.product) {
                        {{ item.product.price * item.quantity | currencyFormat }}
                      } @else {
                        —
                      }
                    </span>
                  </li>
                }
              </ul>
            </section>

            <section class="rounded-2xl border border-border bg-surface p-6 shadow-xs">
              <div class="flex items-start gap-3">
                <span
                  class="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-lg bg-brand-50 text-brand-700"
                >
                  <svg lucideCreditCard class="h-5 w-5"></svg>
                </span>
                <div>
                  <h2 class="text-base font-semibold text-ink">
                    Asynchronous Saga &amp; Sandbox Payment
                  </h2>
                  <p class="mt-1 text-sm text-ink-muted">
                    Submitting your order atomically writes an outbox event via Debezium CDC.
                    Inventory reservation and sandbox payment processing occur asynchronously; you
                    will be redirected to the live tracking view immediately.
                  </p>
                </div>
              </div>
            </section>
          </div>

          <aside class="h-fit rounded-2xl border border-border bg-surface p-6 shadow-xs">
            <h2 class="text-base font-semibold text-ink">Checkout Summary</h2>
            <dl class="mt-4 space-y-2 text-sm">
              <div class="flex justify-between text-ink-muted">
                <dt>Items total</dt>
                <dd class="font-semibold text-ink">
                  {{ cartService.estimatedSubtotal() | currencyFormat }}
                </dd>
              </div>
            </dl>

            <div
              class="mt-4 flex items-start gap-2 rounded-xl bg-surface-muted p-3 text-xs text-ink-muted"
            >
              <svg lucideShieldCheck class="mt-0.5 h-4 w-4 shrink-0 text-success-600"></svg>
              <span>
                Protected by idempotency key
                <code class="font-mono text-ink">{{ idempotencyKey().slice(0, 8) }}…</code>
              </span>
            </div>

            <div class="mt-6 space-y-3">
              <app-button
                variant="primary"
                size="lg"
                [fullWidth]="true"
                [loading]="submitting()"
                [disabled]="hasUnavailableItems()"
                (click)="placeOrder()"
              >
                Place Order
              </app-button>

              <a
                routerLink="/cart"
                class="flex w-full items-center justify-center gap-1.5 text-sm font-medium text-ink-muted hover:text-ink"
              >
                <svg lucideArrowLeft class="h-4 w-4"></svg>
                Back to cart
              </a>
            </div>
          </aside>
        </div>
      }
    </div>
  `,
})
export class CheckoutPageComponent implements OnInit {
  private readonly checkoutApi = inject(CheckoutApi);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  protected readonly cartService = inject(CartService);

  protected readonly submitting = signal(false);
  protected readonly submitError = signal<ApiError | null>(null);
  protected readonly idempotencyKey = signal(generateIdempotencyKey());

  protected readonly hasUnavailableItems = computed(() =>
    this.cartService.hydratedItems().some((i) => i.unavailableReason !== null || !i.product),
  );

  ngOnInit(): void {
    this.revalidateCart();
  }

  protected revalidateCart(): void {
    this.cartService.loadCart().subscribe({
      error: () => undefined,
    });
  }

  protected placeOrder(): void {
    if (this.submitting() || this.hasUnavailableItems()) {
      return;
    }

    this.submitting.set(true);
    this.submitError.set(null);

    // Re-fetch product snapshots right before order submission per AGENTS2.md §9
    this.cartService
      .loadCart()
      .pipe(
        switchMap((freshItems) => {
          const invalid = freshItems.find((i) => i.unavailableReason !== null || !i.product);
          if (invalid || freshItems.length === 0) {
            throw new ApiErrorException({
              status: 409,
              errorCode: 'CART_REVALIDATION_FAILED',
              message:
                invalid?.unavailableReason ??
                'One or more items in your cart changed availability.',
              isNetworkError: false,
            });
          }

          const payloadItems: CreateOrderItemPayload[] = freshItems.map((item) => ({
            productId: item.productId,
            sellerId: item.product!.sellerId,
            productName: item.product!.name,
            unitPrice: item.product!.price,
            quantity: item.quantity,
          }));

          return this.checkoutApi.createOrder({ items: payloadItems }, this.idempotencyKey());
        }),
        switchMap((order) =>
          this.cartService.clearCart().pipe(
            catchError(() => [undefined]),
            switchMap(() => [order]),
          ),
        ),
      )
      .subscribe({
        next: (order) => {
          this.submitting.set(false);
          this.toast.success('Order placed', 'Tracking your order status live.');
          void this.router.navigate(['/account/orders', order.id]);
        },
        error: (err: unknown) => {
          this.submitting.set(false);
          if (err instanceof ApiErrorException) {
            this.submitError.set(err.apiError);
          } else {
            this.submitError.set({
              status: 500,
              errorCode: 'CHECKOUT_ERROR',
              message: 'Could not place your order. You may safely retry with the same key.',
              isNetworkError: false,
            });
          }
        },
      });
  }
}
