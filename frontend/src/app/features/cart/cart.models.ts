import { ProductDto } from '../catalog/catalog.models';

export interface CartItemDto {
  productId: string;
  quantity: number;
  addedAt: string;
}

export interface CartDto {
  buyerId: string;
  items: Record<string, CartItemDto>;
  updatedAt: string;
}

export interface HydratedCartItem {
  productId: string;
  quantity: number;
  addedAt: string;
  product: ProductDto | null;
  availableQuantity: number | null;
  unavailableReason: string | null;
}
