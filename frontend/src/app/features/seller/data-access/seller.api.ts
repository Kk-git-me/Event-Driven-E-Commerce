import { HttpClient, HttpEvent } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, of, throwError } from 'rxjs';
import { ApiErrorException } from '../../../core/http/api-error.models';
import { API_BASE_URL, resolveApiUrl } from '../../../core/http/api-url.token';
import { CategoryDto, InventoryDto, ProductDto } from '../../catalog/catalog.models';
import {
  AdjustStockRequest,
  CreateCategoryRequest,
  CreateProductRequest,
  PreSignedUploadDetails,
  SellerFulfillmentDto,
  ShipFulfillmentRequest,
} from '../seller.models';

@Injectable({ providedIn: 'root' })
export class SellerApi {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);

  getSellerProducts(): Observable<ProductDto[]> {
    return this.http.get<ProductDto[]>(resolveApiUrl(this.apiBaseUrl, '/api/seller/products'));
  }

  createProduct(request: CreateProductRequest): Observable<ProductDto> {
    return this.http.post<ProductDto>(
      resolveApiUrl(this.apiBaseUrl, '/api/seller/products'),
      request,
    );
  }

  updateProduct(productId: string, request: CreateProductRequest): Observable<ProductDto> {
    return this.http.put<ProductDto>(
      resolveApiUrl(this.apiBaseUrl, `/api/seller/products/${encodeURIComponent(productId)}`),
      request,
    );
  }

  deleteProduct(productId: string): Observable<void> {
    return this.http.delete<void>(
      resolveApiUrl(this.apiBaseUrl, `/api/seller/products/${encodeURIComponent(productId)}`),
    );
  }

  createCategory(request: CreateCategoryRequest): Observable<CategoryDto> {
    return this.http.post<CategoryDto>(
      resolveApiUrl(this.apiBaseUrl, '/api/products/categories'),
      request,
    );
  }

  getInventory(productId: string): Observable<InventoryDto | null> {
    return this.http
      .get<InventoryDto>(
        resolveApiUrl(this.apiBaseUrl, `/api/inventory/${encodeURIComponent(productId)}`),
      )
      .pipe(
        catchError((err: unknown) => {
          if (
            err instanceof ApiErrorException &&
            (err.apiError.status === 401 || err.apiError.status === 403)
          ) {
            return throwError(() => err);
          }
          // inventory-service returns 500 (NoSuchElementException) when stock has not been initialized yet
          return of(null);
        }),
      );
  }

  adjustStock(request: AdjustStockRequest): Observable<InventoryDto> {
    return this.http.post<InventoryDto>(
      resolveApiUrl(this.apiBaseUrl, '/api/inventory/stock'),
      request,
    );
  }

  requestUploadUrl(productId: string, contentType: string): Observable<PreSignedUploadDetails> {
    return this.http.post<PreSignedUploadDetails>(
      resolveApiUrl(
        this.apiBaseUrl,
        `/api/seller/products/${encodeURIComponent(productId)}/images/upload-url`,
      ),
      { contentType },
    );
  }

  /**
   * Direct browser PUT to Amazon S3 pre-signed URL.
   * Interceptors automatically omit Bearer token and X-Correlation-Id on non-/api/ URLs.
   */
  uploadFileToS3(uploadUrl: string, file: File): Observable<HttpEvent<void>> {
    return this.http.put<void>(uploadUrl, file, {
      headers: {
        'Content-Type': file.type,
      },
      reportProgress: true,
      observe: 'events',
    });
  }

  confirmUpload(productId: string, s3Key: string): Observable<void> {
    return this.http.post<void>(
      resolveApiUrl(
        this.apiBaseUrl,
        `/api/seller/products/${encodeURIComponent(productId)}/images/confirm`,
      ),
      { s3Key },
    );
  }

  getSellerFulfillments(): Observable<SellerFulfillmentDto[]> {
    return this.http.get<SellerFulfillmentDto[]>(
      resolveApiUrl(this.apiBaseUrl, '/api/seller/orders'),
    );
  }

  getFulfillmentById(fulfillmentId: string): Observable<SellerFulfillmentDto> {
    return this.http.get<SellerFulfillmentDto>(
      resolveApiUrl(
        this.apiBaseUrl,
        `/api/seller/fulfillments/${encodeURIComponent(fulfillmentId)}`,
      ),
    );
  }

  acceptFulfillment(fulfillmentId: string): Observable<SellerFulfillmentDto> {
    return this.http.post<SellerFulfillmentDto>(
      resolveApiUrl(
        this.apiBaseUrl,
        `/api/seller/fulfillments/${encodeURIComponent(fulfillmentId)}/accept`,
      ),
      {},
    );
  }

  shipFulfillment(
    fulfillmentId: string,
    request: ShipFulfillmentRequest = {},
  ): Observable<SellerFulfillmentDto> {
    return this.http.post<SellerFulfillmentDto>(
      resolveApiUrl(
        this.apiBaseUrl,
        `/api/seller/fulfillments/${encodeURIComponent(fulfillmentId)}/ship`,
      ),
      request,
    );
  }

  deliverFulfillment(fulfillmentId: string): Observable<SellerFulfillmentDto> {
    return this.http.post<SellerFulfillmentDto>(
      resolveApiUrl(
        this.apiBaseUrl,
        `/api/seller/fulfillments/${encodeURIComponent(fulfillmentId)}/deliver`,
      ),
      {},
    );
  }
}
