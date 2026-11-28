import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, of } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { API_BASE_URL, resolveApiUrl } from '../../../core/http/api-url.token';
import { PageResponse } from '../../../shared/models/page.model';
import { CategoryDto, InventoryDto, ProductDto, ProductSortValue } from '../catalog.models';

@Injectable({ providedIn: 'root' })
export class CatalogApi {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);
  private readonly authService = inject(AuthService);

  getProducts(
    page = 0,
    size = 12,
    sort: ProductSortValue = 'createdAt,desc',
  ): Observable<PageResponse<ProductDto>> {
    const params = new HttpParams().set('page', page).set('size', size).set('sort', sort);

    return this.http.get<PageResponse<ProductDto>>(
      resolveApiUrl(this.apiBaseUrl, '/api/products'),
      { params },
    );
  }

  getProductsByCategory(
    categoryId: string,
    page = 0,
    size = 12,
    sort: ProductSortValue = 'createdAt,desc',
  ): Observable<PageResponse<ProductDto>> {
    const params = new HttpParams().set('page', page).set('size', size).set('sort', sort);

    return this.http.get<PageResponse<ProductDto>>(
      resolveApiUrl(this.apiBaseUrl, `/api/products/category/${encodeURIComponent(categoryId)}`),
      { params },
    );
  }

  getProductById(productId: string): Observable<ProductDto> {
    return this.http.get<ProductDto>(
      resolveApiUrl(this.apiBaseUrl, `/api/products/${encodeURIComponent(productId)}`),
    );
  }

  getCategories(): Observable<CategoryDto[]> {
    return this.http.get<CategoryDto[]>(resolveApiUrl(this.apiBaseUrl, '/api/products/categories'));
  }

  /**
   * Note: GET /api/inventory/{productId} requires Bearer authentication at the gateway.
   * For unauthenticated visitors, returns null cleanly instead of triggering a 401.
   */
  getInventoryIfAuthenticated(productId: string): Observable<InventoryDto | null> {
    if (!this.authService.isAuthenticated()) {
      return of(null);
    }

    return this.http
      .get<InventoryDto>(
        resolveApiUrl(this.apiBaseUrl, `/api/inventory/${encodeURIComponent(productId)}`),
      )
      .pipe(catchError(() => of(null)));
  }
}
