import { FulfillmentStatus, OrderStatus } from '../../shared/models/status-maps';

export interface CreateOrderItemPayload {
  productId: string;
  sellerId: string;
  productName: string;
  unitPrice: number;
  quantity: number;
}

export interface CreateOrderRequest {
  items: CreateOrderItemPayload[];
}

export interface OrderItemDto {
  id: string;
  productId: string;
  sellerId: string;
  productName: string;
  unitPrice: number;
  quantity: number;
}

export interface SellerFulfillmentSummaryDto {
  id: string;
  sellerId: string;
  status: FulfillmentStatus;
}

export interface OrderDto {
  id: string;
  buyerId: string;
  totalAmount: number;
  status: OrderStatus;
  idempotencyKey: string;
  items: OrderItemDto[];
  fulfillments: SellerFulfillmentSummaryDto[];
  createdAt: string;
}
