import { ProductStatus } from '../../shared/models/status-maps';

export interface CategoryDto {
  id: string;
  name: string;
  slug: string;
  description: string | null;
  createdAt: string;
}

export interface ProductDto {
  id: string;
  sellerId: string;
  categoryId: string;
  categoryName: string;
  name: string;
  description: string | null;
  price: number;
  status: ProductStatus;
  imageKeys: string[];
  createdAt: string;
}

export interface InventoryDto {
  id: string;
  productId: string;
  availableQuantity: number;
  reservedQuantity: number;
  updatedAt: string;
}

export type ProductSortValue = 'createdAt,desc' | 'price,asc' | 'price,desc' | 'name,asc';
