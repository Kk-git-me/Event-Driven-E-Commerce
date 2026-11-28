import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import {
  LucideImage,
  LucidePencil,
  LucidePlus,
  LucideRefreshCw,
  LucideSearch,
  LucideTrash2,
} from '@lucide/angular';
import { catchError, forkJoin, map, of } from 'rxjs';
import { PLATFORM_CONFIG, resolveProductImageUrl } from '../../../core/config/app-config';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { CurrencyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
import { ProductStatus } from '../../../shared/models/status-maps';
import { StatusBadgeComponent } from '../../../shared/ui/badge/status-badge.component';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { ConfirmDialogService } from '../../../shared/ui/dialog/confirm-dialog.service';
import { EmptyStateComponent } from '../../../shared/ui/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../shared/ui/error-state/error-state.component';
import { PageHeaderComponent } from '../../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../../shared/ui/skeleton/skeleton.component';
import { ToastService } from '../../../shared/ui/toast/toast.service';
import { InventoryDto, ProductDto } from '../../catalog/catalog.models';
import { SellerApi } from '../data-access/seller.api';

type StatusFilter = 'ALL' | ProductStatus;

@Component({
  selector: 'app-seller-products-page',
  imports: [
    RouterLink,
    ReactiveFormsModule,
    LucidePlus,
    LucideRefreshCw,
    LucideSearch,
    LucidePencil,
    LucideTrash2,
    LucideImage,
    PageHeaderComponent,
    AppButtonComponent,
    StatusBadgeComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    CurrencyFormatPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header
      title="Product Catalogue"
      subtitle="Manage your listings, pricing, stock levels, and Amazon S3 images."
      [breadcrumbs]="[{ label: 'Seller Hub', route: '/seller' }, { label: 'Products' }]"
    >
      <app-button variant="secondary" size="sm" [loading]="loading()" (click)="loadProducts()">
        <svg lucideRefreshCw class="h-3.5 w-3.5"></svg>
        Refresh
      </app-button>
      <a routerLink="/seller/products/new">
        <app-button variant="primary" size="sm">
          <svg lucidePlus class="h-3.5 w-3.5"></svg>
          Create Product
        </app-button>
      </a>
    </app-page-header>

    <div
      class="mb-6 flex flex-col gap-3 rounded-2xl border border-border bg-surface p-4 sm:flex-row sm:items-center sm:justify-between"
    >
      <div class="relative flex-1 sm:max-w-sm">
        <label for="seller-product-search" class="sr-only">Search seller products</label>
        <svg
          lucideSearch
          class="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-ink-subtle"
        ></svg>
        <input
          id="seller-product-search"
          type="search"
          [formControl]="searchControl"
          placeholder="Search your products..."
          class="w-full rounded-lg border border-border bg-surface py-2 pr-3 pl-9 text-sm text-ink placeholder:text-ink-subtle focus:border-brand-600 focus:outline-hidden"
        />
      </div>

      <div class="flex flex-wrap gap-2" role="group" aria-label="Filter listings by status">
        @for (tab of statusTabs; track tab) {
          <button type="button" (click)="statusFilter.set(tab)" [class]="chipClasses(tab)">
            {{ tab === 'ALL' ? 'All' : tab }}
          </button>
        }
      </div>
    </div>

    @if (loading() && products().length === 0) {
      <app-skeleton shape="row" [count]="5" />
    } @else if (error(); as err) {
      <app-error-state
        title="Unable to load your products"
        [message]="err.message"
        [correlationId]="err.correlationId"
        (retry)="loadProducts()"
      />
    } @else if (filteredProducts().length === 0) {
      <app-empty-state
        [title]="products().length === 0 ? 'No products created yet' : 'No matching products'"
        [description]="
          products().length === 0
            ? 'Create your first listing, set inventory stock, and upload images directly to Amazon S3.'
            : 'Clear your search query or status filter to view all listings.'
        "
      >
        @if (products().length === 0) {
          <a routerLink="/seller/products/new">
            <app-button variant="primary" size="md">Create First Product</app-button>
          </a>
        } @else {
          <app-button variant="secondary" size="sm" (click)="resetFilters()">
            Reset Filters
          </app-button>
        }
      </app-empty-state>
    } @else {
      <div class="overflow-hidden rounded-2xl border border-border bg-surface shadow-xs">
        <div class="overflow-x-auto">
          <table class="min-w-full divide-y divide-border text-sm">
            <thead class="bg-surface-subtle text-left text-xs font-semibold text-ink-muted">
              <tr>
                <th scope="col" class="px-5 py-3">Product</th>
                <th scope="col" class="px-5 py-3">Category</th>
                <th scope="col" class="px-5 py-3">Status</th>
                <th scope="col" class="px-5 py-3 text-right">Price</th>
                <th scope="col" class="px-5 py-3 text-right">Available Stock</th>
                <th scope="col" class="px-5 py-3 text-right">Actions</th>
              </tr>
            </thead>
            <tbody class="divide-y divide-border">
              @for (product of filteredProducts(); track product.id) {
                <tr class="hover:bg-surface-muted/60">
                  <td class="px-5 py-3.5">
                    <div class="flex items-center gap-3">
                      <div
                        class="h-11 w-11 shrink-0 overflow-hidden rounded-lg border border-border bg-surface-subtle"
                      >
                        @if (primaryImage(product); as imgUrl) {
                          <img
                            [src]="imgUrl"
                            [alt]="product.name"
                            class="h-full w-full object-cover"
                          />
                        } @else {
                          <div
                            class="flex h-full w-full items-center justify-center text-ink-subtle"
                          >
                            <svg lucideImage class="h-4 w-4"></svg>
                          </div>
                        }
                      </div>
                      <div class="min-w-0">
                        <p class="truncate font-semibold text-ink">{{ product.name }}</p>
                        <p class="font-mono text-xs text-ink-subtle">
                          {{ product.imageKeys.length }}
                          {{ product.imageKeys.length === 1 ? 'image' : 'images' }}
                        </p>
                      </div>
                    </div>
                  </td>
                  <td class="px-5 py-3.5 text-ink-muted">{{ product.categoryName }}</td>
                  <td class="px-5 py-3.5">
                    <app-status-badge [status]="product.status" />
                  </td>
                  <td class="px-5 py-3.5 text-right font-semibold text-ink">
                    {{ product.price | currencyFormat }}
                  </td>
                  <td class="px-5 py-3.5 text-right text-ink-muted">
                    @if (inventoryMap()[product.id]; as inv) {
                      <span class="font-medium text-ink">{{ inv.availableQuantity }}</span>
                      @if (inv.reservedQuantity > 0) {
                        <span class="block text-[11px] text-ink-subtle">
                          ({{ inv.reservedQuantity }} reserved)
                        </span>
                      }
                    } @else {
                      <span class="text-xs text-ink-subtle">Unset</span>
                    }
                  </td>
                  <td class="px-5 py-3.5 text-right">
                    <div class="inline-flex items-center justify-end gap-2">
                      <a [routerLink]="['/seller/products', product.id, 'edit']">
                        <app-button
                          variant="secondary"
                          size="sm"
                          [ariaLabel]="'Edit ' + product.name"
                        >
                          <svg lucidePencil class="h-3.5 w-3.5"></svg>
                          Edit
                        </app-button>
                      </a>
                      @if (product.status !== 'ARCHIVED') {
                        <app-button
                          variant="destructive"
                          size="sm"
                          [loading]="archivingId() === product.id"
                          [ariaLabel]="'Archive ' + product.name"
                          (click)="archiveProduct(product)"
                        >
                          <svg lucideTrash2 class="h-3.5 w-3.5"></svg>
                          Archive
                        </app-button>
                      }
                    </div>
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      </div>
    }
  `,
})
export class SellerProductsPageComponent implements OnInit {
  private readonly sellerApi = inject(SellerApi);
  private readonly confirmDialog = inject(ConfirmDialogService);
  private readonly toast = inject(ToastService);
  private readonly config = inject(PLATFORM_CONFIG);

  protected readonly products = signal<ProductDto[]>([]);
  protected readonly inventoryMap = signal<Record<string, InventoryDto | null>>({});
  protected readonly loading = signal(true);
  protected readonly archivingId = signal<string | null>(null);
  protected readonly error = signal<ApiError | null>(null);
  protected readonly statusFilter = signal<StatusFilter>('ALL');
  protected readonly searchTerm = signal('');
  protected readonly searchControl = new FormControl('', { nonNullable: true });

  protected readonly statusTabs: StatusFilter[] = ['ALL', 'ACTIVE', 'DRAFT', 'ARCHIVED'];

  protected readonly filteredProducts = computed(() => {
    const query = this.searchTerm().trim().toLowerCase();
    const status = this.statusFilter();

    return this.products().filter((p) => {
      if (status !== 'ALL' && p.status !== status) {
        return false;
      }
      if (!query) {
        return true;
      }
      return (
        p.name.toLowerCase().includes(query) ||
        p.categoryName.toLowerCase().includes(query) ||
        (p.description ?? '').toLowerCase().includes(query)
      );
    });
  });

  ngOnInit(): void {
    this.searchControl.valueChanges.subscribe((value) => this.searchTerm.set(value));
    this.loadProducts();
  }

  loadProducts(): void {
    this.loading.set(true);
    this.error.set(null);

    this.sellerApi.getSellerProducts().subscribe({
      next: (items) => {
        this.products.set(items);
        this.loading.set(false);
        this.loadInventories(items);
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.error.set(
          err instanceof ApiErrorException
            ? err.apiError
            : {
                status: 500,
                errorCode: 'LOAD_ERROR',
                message: 'Could not load seller products.',
                isNetworkError: false,
              },
        );
      },
    });
  }

  archiveProduct(product: ProductDto): void {
    this.confirmDialog
      .confirm({
        title: `Archive "${product.name}"?`,
        message:
          'Archiving hides the product from public buyers while preserving historical order records.',
        confirmLabel: 'Archive product',
        cancelLabel: 'Cancel',
        destructive: true,
      })
      .subscribe((confirmed) => {
        if (!confirmed) {
          return;
        }
        this.archivingId.set(product.id);
        this.sellerApi.deleteProduct(product.id).subscribe({
          next: () => {
            this.archivingId.set(null);
            this.products.update((current) =>
              current.map((item) =>
                item.id === product.id ? { ...item, status: 'ARCHIVED' } : item,
              ),
            );
            this.toast.success('Product archived', `${product.name} is now archived.`);
          },
          error: (err: unknown) => {
            this.archivingId.set(null);
            const msg =
              err instanceof ApiErrorException
                ? err.apiError.message
                : 'Unable to archive product.';
            this.toast.error('Archive failed', msg);
          },
        });
      });
  }

  protected resetFilters(): void {
    this.searchControl.setValue('');
    this.statusFilter.set('ALL');
  }

  protected primaryImage(product: ProductDto): string | null {
    const firstKey = product.imageKeys?.[0];
    return resolveProductImageUrl(firstKey, this.config.imageBaseUrl);
  }

  protected chipClasses(tab: StatusFilter): string {
    const active = this.statusFilter() === tab;
    return active
      ? 'rounded-full border border-brand-600 bg-brand-50 px-3 py-1 text-xs font-semibold text-brand-700'
      : 'rounded-full border border-border bg-surface px-3 py-1 text-xs font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink';
  }

  private loadInventories(items: ProductDto[]): void {
    if (items.length === 0) {
      this.inventoryMap.set({});
      return;
    }

    const lookups = items.map((item) =>
      this.sellerApi.getInventory(item.id).pipe(
        catchError(() => of(null)),
        map((inv) => [item.id, inv] as const),
      ),
    );

    forkJoin(lookups).subscribe((entries) => {
      this.inventoryMap.set(Object.fromEntries(entries));
    });
  }
}
