import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { LucideRotateCcw, LucideSearch } from '@lucide/angular';
import { forkJoin } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { PageResponse } from '../../../shared/models/page.model';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { EmptyStateComponent } from '../../../shared/ui/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../shared/ui/error-state/error-state.component';
import { PageHeaderComponent } from '../../../shared/ui/page-header/page-header.component';
import { PaginationComponent } from '../../../shared/ui/pagination/pagination.component';
import { SkeletonComponent } from '../../../shared/ui/skeleton/skeleton.component';
import { ToastService } from '../../../shared/ui/toast/toast.service';
import { CartService } from '../../cart/data-access/cart.service';
import { CategoryDto, ProductDto, ProductSortValue } from '../catalog.models';
import { ProductCardComponent } from '../components/product-card.component';
import { CatalogApi } from '../data-access/catalog.api';

@Component({
  selector: 'app-product-list-page',
  imports: [
    LucideSearch,
    LucideRotateCcw,
    PageHeaderComponent,
    ProductCardComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    PaginationComponent,
    AppButtonComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="mx-auto max-w-7xl px-4 py-8 sm:px-6 lg:px-8">
      <app-page-header
        title="Product Catalogue"
        subtitle="Browse active listings across our multi-vendor marketplace."
        [breadcrumbs]="[{ label: 'Storefront', route: '/' }, { label: 'Catalogue' }]"
      />

      <section
        aria-label="Catalogue filters"
        class="mb-6 rounded-2xl border border-border bg-surface p-4 shadow-xs"
      >
        <div class="grid gap-4 md:grid-cols-[1fr_220px_220px_auto] md:items-end">
          <div>
            <label for="catalog-search" class="mb-1.5 block text-xs font-medium text-ink-muted">
              Search loaded page
            </label>
            <div class="relative">
              <svg
                lucideSearch
                class="pointer-events-none absolute top-1/2 left-3 h-4 w-4 -translate-y-1/2 text-ink-subtle"
              ></svg>
              <input
                id="catalog-search"
                type="search"
                [value]="searchTerm()"
                (input)="onSearchInput($event)"
                placeholder="Filter products on this page..."
                class="w-full rounded-lg border border-border bg-surface py-2 pr-3 pl-9 text-sm text-ink placeholder:text-ink-subtle focus:border-brand-600 focus:outline-none"
              />
            </div>
          </div>

          <div>
            <label for="catalog-category" class="mb-1.5 block text-xs font-medium text-ink-muted">
              Category
            </label>
            <select
              id="catalog-category"
              [value]="selectedCategoryId() ?? ''"
              (change)="onCategoryChange($event)"
              class="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-ink focus:border-brand-600 focus:outline-none"
            >
              <option value="">All categories</option>
              @for (cat of categories(); track cat.id) {
                <option [value]="cat.id">{{ cat.name }}</option>
              }
            </select>
          </div>

          <div>
            <label for="catalog-sort" class="mb-1.5 block text-xs font-medium text-ink-muted">
              Sort by
            </label>
            <select
              id="catalog-sort"
              [value]="selectedSort()"
              (change)="onSortChange($event)"
              class="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-ink focus:border-brand-600 focus:outline-none"
            >
              <option value="createdAt,desc">Newest first</option>
              <option value="price,asc">Price: Low to high</option>
              <option value="price,desc">Price: High to low</option>
              <option value="name,asc">Name: A to Z</option>
            </select>
          </div>

          <div>
            <app-button
              variant="secondary"
              size="md"
              [disabled]="!hasActiveFilters()"
              (click)="resetFilters()"
            >
              <svg lucideRotateCcw class="h-4 w-4"></svg>
              Reset
            </app-button>
          </div>
        </div>
      </section>

      @if (loading()) {
        <app-skeleton shape="card" [count]="6" />
      } @else if (error()) {
        <app-error-state
          [message]="error()!.message"
          [correlationId]="error()!.correlationId"
          (retry)="loadCatalogue()"
        />
      } @else if (filteredProducts().length === 0) {
        <app-empty-state
          title="No products match your criteria"
          description="Try clearing your search term or selecting a different category."
        >
          @if (hasActiveFilters()) {
            <app-button variant="secondary" size="sm" (click)="resetFilters()">
              Clear filters
            </app-button>
          }
        </app-empty-state>
      } @else {
        <div class="grid gap-6 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
          @for (product of filteredProducts(); track product.id) {
            <app-product-card
              [product]="product"
              [showAddToCart]="!authService.isSeller()"
              [adding]="cartService.mutatingProductIds().has(product.id)"
              (addToCart)="onAddToCart($event)"
            />
          }
        </div>

        @if (pageData(); as page) {
          <div class="mt-8">
            <app-pagination
              [page]="page.number"
              [totalPages]="page.totalPages"
              [totalElements]="page.totalElements"
              (pageChange)="onPageChange($event)"
            />
          </div>
        }
      }
    </div>
  `,
})
export class ProductListPageComponent implements OnInit {
  private readonly catalogApi = inject(CatalogApi);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  protected readonly authService = inject(AuthService);
  protected readonly cartService = inject(CartService);

  protected readonly categories = signal<CategoryDto[]>([]);
  protected readonly pageData = signal<PageResponse<ProductDto> | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<ApiError | null>(null);

  protected readonly selectedCategoryId = signal<string | null>(null);
  protected readonly selectedSort = signal<ProductSortValue>('createdAt,desc');
  protected readonly currentPage = signal(0);
  protected readonly searchTerm = signal('');

  protected readonly hasActiveFilters = computed(
    () =>
      this.selectedCategoryId() !== null ||
      this.selectedSort() !== 'createdAt,desc' ||
      this.searchTerm().trim().length > 0,
  );

  protected readonly filteredProducts = computed(() => {
    const items = this.pageData()?.content ?? [];
    const term = this.searchTerm().trim().toLowerCase();
    if (!term) {
      return items;
    }
    return items.filter(
      (p) =>
        p.name.toLowerCase().includes(term) ||
        (p.description?.toLowerCase().includes(term) ?? false) ||
        p.categoryName.toLowerCase().includes(term),
    );
  });

  ngOnInit(): void {
    const params = this.route.snapshot.queryParamMap;
    const cat = params.get('categoryId');
    const pageParam = Number(params.get('page') ?? '0');
    const sortParam = params.get('sort') as ProductSortValue | null;

    if (cat) {
      this.selectedCategoryId.set(cat);
    }
    if (Number.isInteger(pageParam) && pageParam >= 0) {
      this.currentPage.set(pageParam);
    }
    if (sortParam) {
      this.selectedSort.set(sortParam);
    }

    this.loadCatalogue();
  }

  protected loadCatalogue(): void {
    this.loading.set(true);
    this.error.set(null);

    const catId = this.selectedCategoryId();
    const products$ = catId
      ? this.catalogApi.getProductsByCategory(catId, this.currentPage(), 12, this.selectedSort())
      : this.catalogApi.getProducts(this.currentPage(), 12, this.selectedSort());

    forkJoin({
      categories: this.catalogApi.getCategories(),
      products: products$,
    }).subscribe({
      next: ({ categories, products }) => {
        this.categories.set(categories);
        this.pageData.set(products);
        this.loading.set(false);
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.error.set(
          err instanceof ApiErrorException
            ? err.apiError
            : {
                status: 500,
                errorCode: 'CATALOG_LOAD_ERROR',
                message: 'Could not load the product catalogue.',
                isNetworkError: false,
              },
        );
      },
    });
  }

  protected onSearchInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    this.searchTerm.set(input.value);
  }

  protected onCategoryChange(event: Event): void {
    const select = event.target as HTMLSelectElement;
    this.selectedCategoryId.set(select.value || null);
    this.currentPage.set(0);
    this.syncQueryParams();
    this.loadCatalogue();
  }

  protected onSortChange(event: Event): void {
    const select = event.target as HTMLSelectElement;
    this.selectedSort.set(select.value as ProductSortValue);
    this.currentPage.set(0);
    this.syncQueryParams();
    this.loadCatalogue();
  }

  protected onPageChange(page: number): void {
    this.currentPage.set(page);
    this.syncQueryParams();
    this.loadCatalogue();
  }

  protected resetFilters(): void {
    this.selectedCategoryId.set(null);
    this.selectedSort.set('createdAt,desc');
    this.currentPage.set(0);
    this.searchTerm.set('');
    this.syncQueryParams();
    this.loadCatalogue();
  }

  protected onAddToCart(product: ProductDto): void {
    if (!this.authService.isAuthenticated()) {
      this.toast.info('Sign in required', 'Sign in as a buyer to add items to your cart.');
      void this.router.navigate(['/login'], {
        queryParams: { returnUrl: this.router.url },
      });
      return;
    }

    this.cartService.addItem(product.id, 1).subscribe({
      next: () => {
        this.toast.success('Added to cart', `${product.name} added to your shopping cart.`);
      },
      error: (err: unknown) => {
        const message =
          err instanceof ApiErrorException ? err.apiError.message : 'Unable to add item to cart.';
        this.toast.error('Cart error', message);
      },
    });
  }

  private syncQueryParams(): void {
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: {
        categoryId: this.selectedCategoryId(),
        page: this.currentPage() > 0 ? this.currentPage() : null,
        sort: this.selectedSort() !== 'createdAt,desc' ? this.selectedSort() : null,
      },
      queryParamsHandling: 'merge',
      replaceUrl: true,
    });
  }
}
