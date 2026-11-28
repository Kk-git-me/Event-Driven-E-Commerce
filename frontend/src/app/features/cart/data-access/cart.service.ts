import { HttpClient } from '@angular/common/http';
import { Injectable, computed, effect, inject, signal } from '@angular/core';
import { Observable, catchError, forkJoin, map, of, switchMap, tap, throwError } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { API_BASE_URL, resolveApiUrl } from '../../../core/http/api-url.token';
import { CatalogApi } from '../../catalog/data-access/catalog.api';
import { CartDto, HydratedCartItem } from '../cart.models';

@Injectable({ providedIn: 'root' })
export class CartService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);
  private readonly authService = inject(AuthService);
  private readonly catalogApi = inject(CatalogApi);

  private readonly _cart = signal<CartDto | null>(null);
  private readonly _hydratedItems = signal<HydratedCartItem[]>([]);
  private readonly _loading = signal(false);
  private readonly _mutatingProductIds = signal<ReadonlySet<string>>(new Set());
  private readonly _error = signal<ApiError | null>(null);

  readonly cart = this._cart.asReadonly();
  readonly hydratedItems = this._hydratedItems.asReadonly();
  readonly loading = this._loading.asReadonly();
  readonly mutatingProductIds = this._mutatingProductIds.asReadonly();
  readonly error = this._error.asReadonly();

  readonly itemCount = computed(() => {
    const items = this._cart()?.items;
    if (!items) {
      return 0;
    }
    return Object.values(items).reduce((sum, item) => sum + item.quantity, 0);
  });

  // Clearly non-authoritative display estimate per AGENTS2.md §9; authoritative total is calculated on checkout
  readonly estimatedSubtotal = computed(() =>
    this._hydratedItems().reduce((sum, item) => {
      if (!item.product || item.product.status !== 'ACTIVE') {
        return sum;
      }
      return sum + item.product.price * item.quantity;
    }, 0),
  );

  constructor() {
    effect(() => {
      if (!this.authService.isAuthenticated()) {
        this.resetState();
      }
    });
  }

  loadCart(): Observable<HydratedCartItem[]> {
    if (!this.authService.isAuthenticated()) {
      this.resetState();
      return of([]);
    }

    this._loading.set(true);
    this._error.set(null);

    return this.http.get<CartDto>(resolveApiUrl(this.apiBaseUrl, '/api/cart')).pipe(
      switchMap((cart) => this.hydrateCart(cart)),
      tap({
        next: () => this._loading.set(false),
        error: (err: unknown) => {
          this._loading.set(false);
          this.captureError(err);
        },
      }),
    );
  }

  addItem(productId: string, quantity: number): Observable<HydratedCartItem[]> {
    this.setMutating(productId, true);
    this._error.set(null);

    return this.http
      .post<CartDto>(resolveApiUrl(this.apiBaseUrl, '/api/cart/items'), { productId, quantity })
      .pipe(
        switchMap((cart) => this.hydrateCart(cart)),
        tap({
          next: () => this.setMutating(productId, false),
          error: (err: unknown) => {
            this.setMutating(productId, false);
            this.captureError(err);
          },
        }),
      );
  }

  updateQuantity(productId: string, quantity: number): Observable<HydratedCartItem[]> {
    this.setMutating(productId, true);
    this._error.set(null);

    return this.http
      .put<CartDto>(
        resolveApiUrl(this.apiBaseUrl, `/api/cart/items/${encodeURIComponent(productId)}`),
        { quantity },
      )
      .pipe(
        switchMap((cart) => this.hydrateCart(cart)),
        tap({
          next: () => this.setMutating(productId, false),
          error: (err: unknown) => {
            this.setMutating(productId, false);
            this.captureError(err);
          },
        }),
      );
  }

  removeItem(productId: string): Observable<HydratedCartItem[]> {
    this.setMutating(productId, true);
    this._error.set(null);

    return this.http
      .delete<CartDto>(
        resolveApiUrl(this.apiBaseUrl, `/api/cart/items/${encodeURIComponent(productId)}`),
      )
      .pipe(
        switchMap((cart) => this.hydrateCart(cart)),
        tap({
          next: () => this.setMutating(productId, false),
          error: (err: unknown) => {
            this.setMutating(productId, false);
            this.captureError(err);
          },
        }),
      );
  }

  clearCart(): Observable<void> {
    this._loading.set(true);
    this._error.set(null);

    return this.http.delete<void>(resolveApiUrl(this.apiBaseUrl, '/api/cart')).pipe(
      tap({
        next: () => {
          this._cart.set(null);
          this._hydratedItems.set([]);
          this._loading.set(false);
        },
        error: (err: unknown) => {
          this._loading.set(false);
          this.captureError(err);
        },
      }),
      catchError((err: unknown) => throwError(() => err)),
    );
  }

  resetState(): void {
    this._cart.set(null);
    this._hydratedItems.set([]);
    this._loading.set(false);
    this._error.set(null);
    this._mutatingProductIds.set(new Set());
  }

  private hydrateCart(cart: CartDto): Observable<HydratedCartItem[]> {
    this._cart.set(cart);
    const entries = Object.values(cart.items ?? {});

    if (entries.length === 0) {
      this._hydratedItems.set([]);
      return of([]);
    }

    return forkJoin(
      entries.map((entry) =>
        forkJoin({
          product: this.catalogApi.getProductById(entry.productId).pipe(catchError(() => of(null))),
          inventory: this.catalogApi.getInventoryIfAuthenticated(entry.productId),
        }).pipe(
          map(({ product, inventory }): HydratedCartItem => {
            let unavailableReason: string | null = null;
            if (!product) {
              unavailableReason = 'Product could not be loaded or is no longer available.';
            } else if (product.status !== 'ACTIVE') {
              unavailableReason = 'Product is no longer active.';
            } else if (inventory && inventory.availableQuantity < entry.quantity) {
              unavailableReason =
                inventory.availableQuantity === 0
                  ? 'Currently out of stock.'
                  : `Only ${inventory.availableQuantity} units currently available.`;
            }

            return {
              productId: entry.productId,
              quantity: entry.quantity,
              addedAt: entry.addedAt,
              product,
              availableQuantity: inventory ? inventory.availableQuantity : null,
              unavailableReason,
            };
          }),
        ),
      ),
    ).pipe(tap((hydrated) => this._hydratedItems.set(hydrated)));
  }

  private setMutating(productId: string, active: boolean): void {
    this._mutatingProductIds.update((set) => {
      const next = new Set(set);
      if (active) {
        next.add(productId);
      } else {
        next.delete(productId);
      }
      return next;
    });
  }

  private captureError(err: unknown): void {
    if (err instanceof ApiErrorException) {
      this._error.set(err.apiError);
    } else {
      this._error.set({
        status: 500,
        errorCode: 'CART_ERROR',
        message: 'Unable to update your shopping cart.',
        isNetworkError: false,
      });
    }
  }
}
