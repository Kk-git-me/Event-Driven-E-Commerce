import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  LucideArrowLeft,
  LucideImage,
  LucideMinus,
  LucidePlus,
  LucideShoppingCart,
} from '@lucide/angular';
import { forkJoin } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { PLATFORM_CONFIG, resolveProductImageUrl } from '../../../core/config/app-config';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { CurrencyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
import { DateFormatPipe } from '../../../shared/pipes/date-format.pipe';
import { StatusBadgeComponent } from '../../../shared/ui/badge/status-badge.component';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { ErrorStateComponent } from '../../../shared/ui/error-state/error-state.component';
import { PageHeaderComponent } from '../../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../../shared/ui/skeleton/skeleton.component';
import { ToastService } from '../../../shared/ui/toast/toast.service';
import { CartService } from '../../cart/data-access/cart.service';
import { InventoryDto, ProductDto } from '../catalog.models';
import { CatalogApi } from '../data-access/catalog.api';

@Component({
  selector: 'app-product-detail-page',
  imports: [
    RouterLink,
    LucideArrowLeft,
    LucideImage,
    LucideShoppingCart,
    LucidePlus,
    LucideMinus,
    PageHeaderComponent,
    StatusBadgeComponent,
    AppButtonComponent,
    SkeletonComponent,
    ErrorStateComponent,
    CurrencyFormatPipe,
    DateFormatPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="mx-auto max-w-6xl px-4 py-8 sm:px-6 lg:px-8">
      @if (loading()) {
        <app-skeleton shape="card" [count]="1" />
      } @else if (error()) {
        <app-error-state
          title="Could not load product"
          [message]="error()!.message"
          [correlationId]="error()!.correlationId"
          (retry)="loadProduct()"
        />
        <div class="mt-4">
          <a
            routerLink="/products"
            class="inline-flex items-center gap-1.5 text-sm font-medium text-brand-700 hover:underline"
          >
            <svg lucideArrowLeft class="h-4 w-4"></svg>
            Back to catalogue
          </a>
        </div>
      } @else if (product(); as p) {
        <app-page-header
          [title]="p.name"
          [breadcrumbs]="[
            { label: 'Storefront', route: '/' },
            { label: 'Catalogue', route: '/products' },
            { label: p.categoryName },
          ]"
        >
          <app-status-badge [status]="p.status" />
        </app-page-header>

        <div class="grid gap-8 lg:grid-cols-2">
          <!-- Image Gallery -->
          <div class="space-y-3">
            <div class="aspect-4/3 overflow-hidden rounded-2xl border border-border bg-surface">
              @if (activeImageUrl() && !failedKeys().has(activeImageKey() ?? '')) {
                <img
                  [src]="activeImageUrl()"
                  [alt]="p.name"
                  (error)="markImageFailed(activeImageKey())"
                  class="h-full w-full object-cover"
                />
              } @else {
                <div
                  class="flex h-full w-full flex-col items-center justify-center gap-2 text-ink-muted"
                >
                  <svg lucideImage class="h-12 w-12"></svg>
                  <span class="text-sm">
                    {{
                      p.imageKeys.length > 0
                        ? 'Image hosted in private S3 bucket'
                        : 'No product image uploaded yet'
                    }}
                  </span>
                </div>
              }
            </div>

            @if (p.imageKeys.length > 1) {
              <div class="flex gap-2 overflow-x-auto pb-1">
                @for (key of p.imageKeys; track key; let i = $index) {
                  <button
                    type="button"
                    (click)="selectedImageIndex.set(i)"
                    [attr.aria-label]="'View product image ' + (i + 1)"
                    class="h-16 w-20 shrink-0 overflow-hidden rounded-lg border bg-surface"
                    [class]="
                      selectedImageIndex() === i
                        ? 'border-brand-600 ring-2 ring-brand-600/30'
                        : 'border-border opacity-80 hover:opacity-100'
                    "
                  >
                    @if (resolveImage(key) && !failedKeys().has(key)) {
                      <img
                        [src]="resolveImage(key)"
                        [alt]="p.name"
                        class="h-full w-full object-cover"
                      />
                    } @else {
                      <div class="flex h-full w-full items-center justify-center text-ink-subtle">
                        <svg lucideImage class="h-4 w-4"></svg>
                      </div>
                    }
                  </button>
                }
              </div>
            }
          </div>

          <!-- Purchase Panel -->
          <div class="rounded-2xl border border-border bg-surface p-6 shadow-xs">
            <p class="text-xs font-semibold tracking-wider text-brand-700 uppercase">
              {{ p.categoryName }}
            </p>
            <p class="mt-2 text-3xl font-bold text-ink">{{ p.price | currencyFormat }}</p>

            <div class="mt-4 flex flex-wrap items-center gap-2">
              @if (inventory(); as inv) {
                @if (inv.availableQuantity > 5) {
                  <app-status-badge
                    status="IN_STOCK"
                    [labelOverride]="inv.availableQuantity + ' in stock'"
                  />
                } @else if (inv.availableQuantity > 0) {
                  <app-status-badge
                    status="LOW_STOCK"
                    [labelOverride]="'Only ' + inv.availableQuantity + ' left'"
                  />
                } @else {
                  <app-status-badge status="OUT_OF_STOCK" />
                }
              } @else {
                <span class="text-xs text-ink-muted">
                  {{
                    authService.isAuthenticated()
                      ? 'Inventory record pending from seller.'
                      : 'Sign in to check live inventory availability.'
                  }}
                </span>
              }
            </div>

            <div class="mt-6 border-t border-border pt-5">
              <h2 class="text-sm font-semibold text-ink">Description</h2>
              <p class="mt-2 text-sm leading-relaxed text-ink-muted">
                {{ p.description || 'No description provided for this product.' }}
              </p>
            </div>

            <dl class="mt-6 grid grid-cols-2 gap-3 rounded-xl bg-surface-muted p-4 text-xs">
              <div>
                <dt class="text-ink-subtle">Seller ID</dt>
                <dd class="mt-0.5 truncate font-mono text-ink">{{ p.sellerId }}</dd>
              </div>
              <div>
                <dt class="text-ink-subtle">Listed on</dt>
                <dd class="mt-0.5 text-ink">{{ p.createdAt | dateFormat: 'dateOnly' }}</dd>
              </div>
            </dl>

            @if (!authService.isSeller()) {
              <div class="mt-6 flex flex-wrap items-center gap-3">
                <div class="inline-flex items-center rounded-lg border border-border bg-surface">
                  <button
                    type="button"
                    (click)="decrementQty()"
                    [disabled]="quantity() <= 1"
                    aria-label="Decrease quantity"
                    class="p-2.5 text-ink-muted hover:text-ink disabled:opacity-40"
                  >
                    <svg lucideMinus class="h-4 w-4"></svg>
                  </button>
                  <span class="min-w-10 text-center text-sm font-semibold text-ink">
                    {{ quantity() }}
                  </span>
                  <button
                    type="button"
                    (click)="incrementQty()"
                    aria-label="Increase quantity"
                    class="p-2.5 text-ink-muted hover:text-ink"
                  >
                    <svg lucidePlus class="h-4 w-4"></svg>
                  </button>
                </div>

                <app-button
                  variant="primary"
                  size="lg"
                  [loading]="adding()"
                  [disabled]="inventory()?.availableQuantity === 0"
                  (click)="onAddToCart(p)"
                >
                  <svg lucideShoppingCart class="h-4 w-4"></svg>
                  {{ inventory()?.availableQuantity === 0 ? 'Out of stock' : 'Add to Cart' }}
                </app-button>
              </div>
            }
          </div>
        </div>
      }
    </div>
  `,
})
export class ProductDetailPageComponent implements OnInit {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly catalogApi = inject(CatalogApi);
  private readonly config = inject(PLATFORM_CONFIG);
  private readonly toast = inject(ToastService);
  protected readonly authService = inject(AuthService);
  protected readonly cartService = inject(CartService);

  protected readonly product = signal<ProductDto | null>(null);
  protected readonly inventory = signal<InventoryDto | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly adding = signal(false);
  protected readonly quantity = signal(1);
  protected readonly selectedImageIndex = signal(0);
  protected readonly failedKeys = signal<ReadonlySet<string>>(new Set());

  protected readonly activeImageKey = computed(() => {
    const keys = this.product()?.imageKeys ?? [];
    return keys[this.selectedImageIndex()] ?? null;
  });

  protected readonly activeImageUrl = computed(() => {
    const key = this.activeImageKey();
    return key ? resolveProductImageUrl(key, this.config.imageBaseUrl) : null;
  });

  ngOnInit(): void {
    this.loadProduct();
  }

  protected loadProduct(): void {
    const productId = this.route.snapshot.paramMap.get('productId');
    if (!productId) {
      this.loading.set(false);
      this.error.set({
        status: 404,
        errorCode: 'NOT_FOUND',
        message: 'Product ID is missing.',
        isNetworkError: false,
      });
      return;
    }

    this.loading.set(true);
    this.error.set(null);

    forkJoin({
      product: this.catalogApi.getProductById(productId),
      inventory: this.catalogApi.getInventoryIfAuthenticated(productId),
    }).subscribe({
      next: ({ product, inventory }) => {
        this.product.set(product);
        this.inventory.set(inventory);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.error.set(
          err instanceof ApiErrorException
            ? err.apiError
            : {
                status: 404,
                errorCode: 'PRODUCT_NOT_FOUND',
                message: 'This product could not be found or is no longer active.',
                isNetworkError: false,
              },
        );
      },
    });
  }

  protected resolveImage(key: string): string | null {
    return resolveProductImageUrl(key, this.config.imageBaseUrl);
  }

  protected markImageFailed(key: string | null): void {
    if (!key) {
      return;
    }
    this.failedKeys.update((set) => new Set(set).add(key));
  }

  protected incrementQty(): void {
    const max = this.inventory()?.availableQuantity;
    if (max !== undefined && this.quantity() >= max) {
      return;
    }
    this.quantity.update((q) => q + 1);
  }

  protected decrementQty(): void {
    this.quantity.update((q) => Math.max(1, q - 1));
  }

  protected onAddToCart(product: ProductDto): void {
    if (!this.authService.isAuthenticated()) {
      this.toast.info('Sign in required', 'Sign in as a buyer to add items to your cart.');
      void this.router.navigate(['/login'], {
        queryParams: { returnUrl: this.router.url },
      });
      return;
    }

    this.adding.set(true);
    this.cartService.addItem(product.id, this.quantity()).subscribe({
      next: () => {
        this.adding.set(false);
        this.toast.success('Added to cart', `${this.quantity()} × ${product.name} added.`);
      },
      error: (err: unknown) => {
        this.adding.set(false);
        const msg =
          err instanceof ApiErrorException ? err.apiError.message : 'Unable to add item to cart.';
        this.toast.error('Cart error', msg);
      },
    });
  }
}
