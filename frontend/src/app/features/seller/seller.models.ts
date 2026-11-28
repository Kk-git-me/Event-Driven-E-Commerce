import { FulfillmentStatus } from '../../shared/models/status-maps';

export interface CreateProductRequest {
  categoryId: string;
  name: string;
  description?: string;
  price: number;
}

export interface CreateCategoryRequest {
  name: string;
  slug?: string;
  description?: string;
}

export interface AdjustStockRequest {
  productId: string;
  quantity: number;
}

export interface PreSignedUploadDetails {
  uploadUrl: string;
  s3Key: string;
  expiresInSeconds: number;
}

export interface SellerFulfillmentOrderItemDto {
  id: string;
  productId?: string;
  productName?: string;
  unitPrice?: number;
  quantity?: number;
}

export interface SellerFulfillmentItemDto {
  id: string;
  quantity: number;
  orderItem?: SellerFulfillmentOrderItemDto | null;
}

export interface SellerFulfillmentOrderSummaryDto {
  id: string;
  status?: string;
}

export interface ShipFulfillmentRequest {
  trackingNumber?: string;
  carrier?: string;
}

export interface SellerFulfillmentDto {
  id: string;
  sellerId: string;
  status: FulfillmentStatus;
  createdAt: string;
  updatedAt: string;
  items?: SellerFulfillmentItemDto[] | null;
  order?: SellerFulfillmentOrderSummaryDto | null;
}
