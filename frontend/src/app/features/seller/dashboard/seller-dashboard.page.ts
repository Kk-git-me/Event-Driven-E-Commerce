import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { LucideArrowRight, LucideClipboardList, LucidePackage, LucidePlus } from '@lucide/angular';
import { catchError, forkJoin, of } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { CurrencyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
import { StatusBadgeComponent } from '../../../shared/ui/badge/status-badge.component';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { EmptyStateComponent } from '../../../shared/ui/empty-state/empty-state.component';
import { PageHeaderComponent } from '../../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../../shared/ui/skeleton/skeleton.component';
import { ProductDto } from '../../catalog/catalog.models';
import { SellerApi } from '../data-access/seller.api';
import { SellerFulfillmentDto } from '../seller.models';

@Component({
  selector: 'app-seller-dashboard-page',
  imports: [
    RouterLink,
    LucidePlus,
    LucidePackage,
    LucideClipboardList,
    LucideArrowRight,
    PageHeaderComponent,
    AppButtonComponent,
    StatusBadgeComponent,
    SkeletonComponent,
    EmptyStateComponent,
    CurrencyFormatPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header
      [title]="'Seller Dashboard · ' + displayName()"
      subtitle="Manage product listings, stock inventory, Amazon S3 assets, and order fulfillments."
      [breadcrumbs]="[{ label: 'Seller Hub' }]"
    >
      <a routerLink="/seller/products/new">
        <app-button variant="primary" size="sm">
          <svg lucidePlus class="h-3.5 w-3.5"></svg>
          New Product
        </app-button>
      </a>
    </app-page-header>

    <section aria-label="Seller metrics" class="grid gap-4 sm:grid-cols-3">
      <div class="rounded-2xl border border-border bg-surface p-5 shadow-xs">
        <div class="flex items-center justify-between text-ink-muted">
          <span class="text-xs font-semibold uppercase tracking-wide">Active Listings</span>
          <svg lucidePackage class="h-4 w-4 text-brand-700"></svg>
        </div>
        <p class="mt-2 text-2xl font-bold text-ink">{{ activeListingsCount() }}</p>
        <a
          routerLink="/seller/products"
          class="mt-3 inline-flex items-center gap-1 text-xs font-medium text-brand-700 hover:underline"
        >
          Manage products <svg lucideArrowRight class="h-3 w-3"></svg>
        </a>
      </div>

      <div class="rounded-2xl border border-border bg-surface p-5 shadow-xs">
        <div class="flex items-center justify-between text-ink-muted">
          <span class="text-xs font-semibold uppercase tracking-wide">Total Fulfillments</span>
          <svg lucideClipboardList class="h-4 w-4 text-brand-700"></svg>
        </div>
        <p class="mt-2 text-2xl font-bold text-ink">{{ fulfillments().length }}</p>
        <a
          routerLink="/seller/orders"
          class="mt-3 inline-flex items-center gap-1 text-xs font-medium text-brand-700 hover:underline"
        >
          View fulfillments <svg lucideArrowRight class="h-3 w-3"></svg>
        </a>
      </div>

      <div class="rounded-2xl border border-border bg-surface p-5 shadow-xs">
        <div class="flex items-center justify-between text-ink-muted">
          <span class="text-xs font-semibold uppercase tracking-wide">Pending Allocation</span>
          <svg lucideClipboardList class="h-4 w-4 text-warning-600"></svg>
        </div>
        <p class="mt-2 text-2xl font-bold text-ink">{{ pendingFulfillmentsCount() }}</p>
        <p class="mt-3 text-xs text-ink-muted">Across {{ products().length }} total products</p>
      </div>
    </section>

    <section aria-label="Recent listings" class="mt-8">
      <div class="mb-4 flex items-center justify-between">
        <h2 class="text-lg font-semibold text-ink">Your Recent Listings</h2>
        <a routerLink="/seller/products" class="text-xs font-medium text-brand-700 hover:underline">
          View all products
        </a>
      </div>

      @if (loading()) {
        <app-skeleton shape="row" [count]="3" />
      } @else if (products().length === 0) {
        <app-empty-state
          title="No products published yet"
          description="Create your first product listing, attach inventory stock, and upload Amazon S3 images."
        >
          <a routerLink="/seller/products/new">
            <app-button variant="primary" size="md">Create Product</app-button>
          </a>
        </app-empty-state>
      } @else {
        <div class="space-y-3">
          @for (product of recentProducts(); track product.id) {
            <a
              [routerLink]="['/seller/products', product.id, 'edit']"
              class="flex flex-col justify-between gap-3 rounded-xl border border-border bg-surface p-4 transition-colors hover:border-brand-300 sm:flex-row sm:items-center"
            >
              <div>
                <div class="flex items-center gap-2.5">
                  <p class="font-semibold text-ink">{{ product.name }}</p>
                  <app-status-badge [status]="product.status" />
                </div>
                <p class="mt-1 text-xs text-ink-muted">
                  {{ product.categoryName }} · {{ product.imageKeys.length }} images
                </p>
              </div>
              <div class="flex items-center gap-3">
                <span class="text-sm font-bold text-ink">{{ product.price | currencyFormat }}</span>
                <svg lucideArrowRight class="h-4 w-4 text-ink-subtle"></svg>
              </div>
            </a>
          }
        </div>
      }
    </section>
  `,
})
export class SellerDashboardPageComponent implements OnInit {
  private readonly authService = inject(AuthService);
  private readonly sellerApi = inject(SellerApi);

  protected readonly products = signal<ProductDto[]>([]);
  protected readonly fulfillments = signal<SellerFulfillmentDto[]>([]);
  protected readonly loading = signal(true);

  protected readonly displayName = computed(
    () =>
      this.authService.currentUser()?.name ??
      this.authService.currentUser()?.username ??
      'Merchant',
  );

  protected readonly activeListingsCount = computed(
    () => this.products().filter((p) => p.status === 'ACTIVE').length,
  );

  protected readonly pendingFulfillmentsCount = computed(
    () =>
      this.fulfillments().filter((f) => f.status === 'PENDING' || f.status === 'PROCESSING').length,
  );

  protected readonly recentProducts = computed(() => this.products().slice(0, 4));

  ngOnInit(): void {
    forkJoin({
      products: this.sellerApi.getSellerProducts().pipe(catchError(() => of([]))),
      fulfillments: this.sellerApi.getSellerFulfillments().pipe(catchError(() => of([]))),
    }).subscribe(({ products, fulfillments }) => {
      this.products.set(products);
      this.fulfillments.set(fulfillments);
      this.loading.set(false);
    });
  }
}
