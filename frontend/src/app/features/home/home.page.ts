import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import {
  LucideArrowRight,
  LucideShieldCheck,
  LucideShoppingBag,
  LucideTruck,
} from '@lucide/angular';
import { forkJoin } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { PLATFORM_CONFIG } from '../../core/config/app-config';
import { ApiError, ApiErrorException } from '../../core/http/api-error.models';
import { EmptyStateComponent } from '../../shared/ui/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../shared/ui/error-state/error-state.component';
import { SkeletonComponent } from '../../shared/ui/skeleton/skeleton.component';
import { ToastService } from '../../shared/ui/toast/toast.service';
import { CartService } from '../cart/data-access/cart.service';
import { CategoryDto, ProductDto } from '../catalog/catalog.models';
import { ProductCardComponent } from '../catalog/components/product-card.component';
import { CatalogApi } from '../catalog/data-access/catalog.api';

@Component({
  selector: 'app-home-page',
  imports: [
    RouterLink,
    LucideArrowRight,
    LucideShoppingBag,
    LucideShieldCheck,
    LucideTruck,
    ProductCardComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="mx-auto max-w-7xl space-y-12 px-4 py-10 sm:px-6 lg:px-8">
      <!-- Hero Banner -->
      <section class="rounded-2xl border border-border bg-surface p-8 shadow-xs sm:p-12">
        <p class="text-xs font-semibold tracking-wider text-brand-600 uppercase">
          Event-Driven Commerce Marketplace
        </p>
        <h1 class="mt-2 text-3xl font-bold tracking-tight text-ink sm:text-4xl">
          {{ config.appName }}
        </h1>
        <p class="mt-4 max-w-2xl text-base leading-relaxed text-ink-muted">
          Shop verified seller listings with real-time inventory reservation, idempotent checkout,
          and live order status tracking.
        </p>

        <div class="mt-6 flex flex-wrap gap-3">
          <a
            routerLink="/products"
            class="inline-flex items-center gap-2 rounded-lg bg-brand-600 px-5 py-2.5 text-sm font-medium text-white hover:bg-brand-700"
          >
            Browse Catalogue
            <svg lucideArrowRight class="h-4 w-4"></svg>
          </a>
          @if (!authService.isAuthenticated()) {
            <a
              routerLink="/register"
              class="inline-flex items-center gap-2 rounded-lg border border-border bg-surface px-5 py-2.5 text-sm font-medium text-ink hover:bg-surface-subtle"
            >
              Create Buyer or Seller Account
            </a>
          } @else if (authService.isSeller()) {
            <a
              routerLink="/seller"
              class="inline-flex items-center gap-2 rounded-lg border border-border bg-surface px-5 py-2.5 text-sm font-medium text-ink hover:bg-surface-subtle"
            >
              Open Seller Hub
            </a>
          } @else {
            <a
              routerLink="/account/orders"
              class="inline-flex items-center gap-2 rounded-lg border border-border bg-surface px-5 py-2.5 text-sm font-medium text-ink hover:bg-surface-subtle"
            >
              Track My Orders
            </a>
          }
        </div>

        <div class="mt-10 grid gap-4 sm:grid-cols-3">
          <div class="rounded-xl border border-border bg-surface-muted p-4">
            <svg lucideShoppingBag class="h-5 w-5 text-brand-600"></svg>
            <h2 class="mt-2.5 text-sm font-semibold text-ink">Curated Multi-Vendor Catalogue</h2>
            <p class="mt-1 text-xs text-ink-muted">
              Server-paginated products organized by category with seller ownership.
            </p>
          </div>
          <div class="rounded-xl border border-border bg-surface-muted p-4">
            <svg lucideTruck class="h-5 w-5 text-brand-600"></svg>
            <h2 class="mt-2.5 text-sm font-semibold text-ink">Live Saga Order Tracking</h2>
            <p class="mt-1 text-xs text-ink-muted">
              Real-time SSE updates as inventory, payment, and fulfilment progress.
            </p>
          </div>
          <div class="rounded-xl border border-border bg-surface-muted p-4">
            <svg lucideShieldCheck class="h-5 w-5 text-brand-600"></svg>
            <h2 class="mt-2.5 text-sm font-semibold text-ink">Direct Amazon S3 Uploads</h2>
            <p class="mt-1 text-xs text-ink-muted">
              Sellers upload high-resolution product media using pre-signed S3 URLs.
            </p>
          </div>
        </div>
      </section>

      <!-- Categories Strip -->
      @if (categories().length > 0) {
        <section aria-labelledby="home-categories-heading">
          <div class="mb-4 flex items-center justify-between">
            <h2 id="home-categories-heading" class="text-xl font-bold text-ink">
              Shop by Category
            </h2>
            <a routerLink="/products" class="text-sm font-medium text-brand-700 hover:underline">
              View all
            </a>
          </div>
          <div class="flex flex-wrap gap-2.5">
            @for (cat of categories(); track cat.id) {
              <a
                [routerLink]="['/products']"
                [queryParams]="{ categoryId: cat.id }"
                class="rounded-xl border border-border bg-surface px-4 py-2.5 text-sm font-medium text-ink transition-colors hover:border-brand-600 hover:bg-brand-50 hover:text-brand-700"
              >
                {{ cat.name }}
              </a>
            }
          </div>
        </section>
      }

      <!-- Featured / Latest Products -->
      <section aria-labelledby="home-products-heading">
        <div class="mb-5 flex items-center justify-between">
          <div>
            <h2 id="home-products-heading" class="text-xl font-bold text-ink">Latest Arrivals</h2>
            <p class="mt-0.5 text-sm text-ink-muted">
              Live listings fetched directly from the Product Service.
            </p>
          </div>
          <a
            routerLink="/products"
            class="inline-flex items-center gap-1 text-sm font-medium text-brand-700 hover:underline"
          >
            All products
            <svg lucideArrowRight class="h-4 w-4"></svg>
          </a>
        </div>

        @if (loading()) {
          <app-skeleton shape="card" [count]="4" />
        } @else if (error()) {
          <app-error-state
            title="Could not load storefront products"
            [message]="error()!.message"
            [correlationId]="error()!.correlationId"
            (retry)="loadHomeData()"
          />
        } @else if (products().length === 0) {
          <app-empty-state
            title="No active products listed yet"
            description="Sellers can sign in and publish products to see them featured on the storefront."
          />
        } @else {
          <div class="grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
            @for (product of products(); track product.id) {
              <app-product-card
                [product]="product"
                [showAddToCart]="!authService.isSeller()"
                [adding]="cartService.mutatingProductIds().has(product.id)"
                (addToCart)="onAddToCart($event)"
              />
            }
          </div>
        }
      </section>
    </div>
  `,
})
export class HomePageComponent implements OnInit {
  private readonly catalogApi = inject(CatalogApi);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  protected readonly config = inject(PLATFORM_CONFIG);
  protected readonly authService = inject(AuthService);
  protected readonly cartService = inject(CartService);

  protected readonly categories = signal<CategoryDto[]>([]);
  protected readonly products = signal<ProductDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);

  ngOnInit(): void {
    this.loadHomeData();
  }

  protected loadHomeData(): void {
    this.loading.set(true);
    this.error.set(null);

    forkJoin({
      categories: this.catalogApi.getCategories(),
      productsPage: this.catalogApi.getProducts(0, 8, 'createdAt,desc'),
    }).subscribe({
      next: ({ categories, productsPage }) => {
        this.categories.set(categories);
        this.products.set(productsPage.content);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.error.set(
          err instanceof ApiErrorException
            ? err.apiError
            : {
                status: 500,
                errorCode: 'HOME_LOAD_ERROR',
                message: 'Could not reach the product catalogue service.',
                isNetworkError: false,
              },
        );
      },
    });
  }

  protected onAddToCart(product: ProductDto): void {
    if (!this.authService.isAuthenticated()) {
      this.toast.info('Sign in required', 'Sign in as a buyer to add items to your cart.');
      void this.router.navigate(['/login'], { queryParams: { returnUrl: '/' } });
      return;
    }

    this.cartService.addItem(product.id, 1).subscribe({
      next: () => {
        this.toast.success('Added to cart', `${product.name} added to your shopping cart.`);
      },
      error: (err: unknown) => {
        const msg =
          err instanceof ApiErrorException ? err.apiError.message : 'Unable to add item to cart.';
        this.toast.error('Cart error', msg);
      },
    });
  }
}
