import { ChangeDetectionStrategy, Component, OnInit, computed, inject } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import {
  LucideArrowRight,
  LucideImage,
  LucideMinus,
  LucidePlus,
  LucideTrash2,
} from '@lucide/angular';
import { PLATFORM_CONFIG, resolveProductImageUrl } from '../../core/config/app-config';
import { ApiErrorException } from '../../core/http/api-error.models';
import { CurrencyFormatPipe } from '../../shared/pipes/currency-format.pipe';
import { AppButtonComponent } from '../../shared/ui/button/button.component';
import { ConfirmDialogService } from '../../shared/ui/dialog/confirm-dialog.service';
import { EmptyStateComponent } from '../../shared/ui/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../shared/ui/error-state/error-state.component';
import { PageHeaderComponent } from '../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../shared/ui/skeleton/skeleton.component';
import { ToastService } from '../../shared/ui/toast/toast.service';
import { HydratedCartItem } from './cart.models';
import { CartService } from './data-access/cart.service';

@Component({
  selector: 'app-cart-page',
  imports: [
    RouterLink,
    LucidePlus,
    LucideMinus,
    LucideTrash2,
    LucideArrowRight,
    LucideImage,
    PageHeaderComponent,
    AppButtonComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    CurrencyFormatPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="mx-auto max-w-6xl px-4 py-8 sm:px-6 lg:px-8">
      <app-page-header
        title="Shopping Cart"
        subtitle="Review quantities before checkout; prices and stock are revalidated at order submission."
        [breadcrumbs]="[{ label: 'Storefront', route: '/' }, { label: 'Cart' }]"
      >
        @if (cartService.hydratedItems().length > 0) {
          <app-button variant="secondary" size="sm" (click)="confirmClearCart()">
            <svg lucideTrash2 class="h-4 w-4"></svg>
            Clear cart
          </app-button>
        }
      </app-page-header>

      @if (cartService.loading()) {
        <app-skeleton shape="row" [count]="3" />
      } @else if (cartService.error()) {
        <app-error-state
          title="Could not load cart"
          [message]="cartService.error()!.message"
          [correlationId]="cartService.error()!.correlationId"
          (retry)="reloadCart()"
        />
      } @else if (cartService.hydratedItems().length === 0) {
        <app-empty-state
          title="Your cart is empty"
          description="Explore our product catalogue to add items to your cart."
        >
          <a
            routerLink="/products"
            class="inline-flex items-center gap-2 rounded-lg bg-brand-600 px-4 py-2 text-sm font-medium text-white hover:bg-brand-700"
          >
            Browse Catalogue
            <svg lucideArrowRight class="h-4 w-4"></svg>
          </a>
        </app-empty-state>
      } @else {
        <div class="grid gap-8 lg:grid-cols-[1fr_340px]">
          <div class="space-y-4">
            @for (item of cartService.hydratedItems(); track item.productId) {
              <article
                class="flex flex-col gap-4 rounded-2xl border border-border bg-surface p-4 shadow-xs sm:flex-row sm:items-center"
              >
                <a
                  [routerLink]="['/products', item.productId]"
                  class="h-20 w-24 shrink-0 overflow-hidden rounded-xl border border-border bg-surface-subtle"
                >
                  @if (imageForItem(item)) {
                    <img
                      [src]="imageForItem(item)"
                      [alt]="item.product?.name ?? 'Product'"
                      class="h-full w-full object-cover"
                    />
                  } @else {
                    <div class="flex h-full w-full items-center justify-center text-ink-subtle">
                      <svg lucideImage class="h-6 w-6"></svg>
                    </div>
                  }
                </a>

                <div class="min-w-0 flex-1">
                  <h2 class="truncate text-base font-semibold text-ink">
                    <a [routerLink]="['/products', item.productId]" class="hover:underline">
                      {{ item.product?.name ?? 'Product ' + item.productId }}
                    </a>
                  </h2>
                  @if (item.product) {
                    <p class="mt-0.5 text-xs text-ink-muted">{{ item.product.categoryName }}</p>
                    <p class="mt-1 text-sm font-semibold text-ink">
                      {{ item.product.price | currencyFormat }} each
                    </p>
                  }
                  @if (item.unavailableReason) {
                    <p role="alert" class="mt-1.5 text-xs font-medium text-danger-600">
                      {{ item.unavailableReason }}
                    </p>
                  }
                </div>

                <div class="flex items-center justify-between gap-4 sm:justify-end">
                  <div class="inline-flex items-center rounded-lg border border-border bg-surface">
                    <button
                      type="button"
                      (click)="changeQuantity(item, item.quantity - 1)"
                      [disabled]="
                        item.quantity <= 1 || cartService.mutatingProductIds().has(item.productId)
                      "
                      aria-label="Decrease quantity"
                      class="p-2 text-ink-muted hover:text-ink disabled:opacity-40"
                    >
                      <svg lucideMinus class="h-3.5 w-3.5"></svg>
                    </button>
                    <span class="min-w-8 text-center text-sm font-semibold text-ink">
                      {{ item.quantity }}
                    </span>
                    <button
                      type="button"
                      (click)="changeQuantity(item, item.quantity + 1)"
                      [disabled]="cartService.mutatingProductIds().has(item.productId)"
                      aria-label="Increase quantity"
                      class="p-2 text-ink-muted hover:text-ink disabled:opacity-40"
                    >
                      <svg lucidePlus class="h-3.5 w-3.5"></svg>
                    </button>
                  </div>

                  <button
                    type="button"
                    (click)="removeItem(item.productId)"
                    [disabled]="cartService.mutatingProductIds().has(item.productId)"
                    aria-label="Remove item from cart"
                    class="rounded-lg p-2 text-ink-subtle hover:bg-danger-50 hover:text-danger-600 disabled:opacity-40"
                  >
                    <svg lucideTrash2 class="h-4 w-4"></svg>
                  </button>
                </div>
              </article>
            }
          </div>

          <aside class="h-fit rounded-2xl border border-border bg-surface p-6 shadow-xs">
            <h2 class="text-base font-semibold text-ink">Order Summary</h2>
            <dl class="mt-4 space-y-2.5 text-sm">
              <div class="flex justify-between text-ink-muted">
                <dt>Items ({{ cartService.itemCount() }})</dt>
                <dd class="font-medium text-ink">
                  {{ cartService.estimatedSubtotal() | currencyFormat }}
                </dd>
              </div>
            </dl>
            <p class="mt-3 text-xs text-ink-subtle">
              Estimated subtotal shown for convenience. Authoritative prices and stock are
              revalidated on checkout.
            </p>

            @if (hasUnavailableItems()) {
              <p role="alert" class="mt-3 text-xs font-medium text-danger-600">
                Remove or adjust unavailable items before proceeding to checkout.
              </p>
            }

            <div class="mt-5">
              <app-button
                variant="primary"
                size="lg"
                [fullWidth]="true"
                [disabled]="hasUnavailableItems()"
                (click)="goToCheckout()"
              >
                Proceed to Checkout
                <svg lucideArrowRight class="h-4 w-4"></svg>
              </app-button>
            </div>
          </aside>
        </div>
      }
    </div>
  `,
})
export class CartPageComponent implements OnInit {
  private readonly router = inject(Router);
  private readonly config = inject(PLATFORM_CONFIG);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly toast = inject(ToastService);
  protected readonly cartService = inject(CartService);

  protected readonly hasUnavailableItems = computed(() =>
    this.cartService.hydratedItems().some((i) => i.unavailableReason !== null),
  );

  ngOnInit(): void {
    this.reloadCart();
  }

  protected reloadCart(): void {
    this.cartService.loadCart().subscribe({
      error: () => undefined,
    });
  }

  protected imageForItem(item: HydratedCartItem): string | null {
    const key = item.product?.imageKeys?.[0];
    return key ? resolveProductImageUrl(key, this.config.imageBaseUrl) : null;
  }

  protected changeQuantity(item: HydratedCartItem, nextQty: number): void {
    if (nextQty < 1) {
      return;
    }
    this.cartService.updateQuantity(item.productId, nextQty).subscribe({
      error: (err: unknown) => {
        const msg = err instanceof ApiErrorException ? err.apiError.message : 'Update failed.';
        this.toast.error('Could not update quantity', msg);
      },
    });
  }

  protected removeItem(productId: string): void {
    this.cartService.removeItem(productId).subscribe({
      next: () => this.toast.info('Removed', 'Item removed from cart.'),
      error: (err: unknown) => {
        const msg = err instanceof ApiErrorException ? err.apiError.message : 'Remove failed.';
        this.toast.error('Could not remove item', msg);
      },
    });
  }

  protected confirmClearCart(): void {
    this.confirmDialog
      .confirm({
        title: 'Clear shopping cart',
        message: 'Remove all items from your shopping cart?',
        confirmLabel: 'Clear Cart',
        destructive: true,
      })
      .subscribe((confirmed) => {
        if (!confirmed) {
          return;
        }
        this.cartService.clearCart().subscribe({
          next: () => this.toast.info('Cart cleared'),
          error: (err: unknown) => {
            const msg =
              err instanceof ApiErrorException ? err.apiError.message : 'Unable to clear cart.';
            this.toast.error('Clear cart failed', msg);
          },
        });
      });
  }

  protected goToCheckout(): void {
    void this.router.navigateByUrl('/checkout');
  }
}
