import { Routes } from '@angular/router';
import { unsavedChangesGuard } from './product-editor/unsaved-changes.guard';

export const SELLER_ROUTES: Routes = [
  {
    path: '',
    title: 'Seller Dashboard',
    loadComponent: () =>
      import('./dashboard/seller-dashboard.page').then((m) => m.SellerDashboardPageComponent),
  },
  {
    path: 'products',
    title: 'Seller Products',
    loadComponent: () =>
      import('./products/seller-products.page').then((m) => m.SellerProductsPageComponent),
  },
  {
    path: 'products/new',
    title: 'Create Product',
    canDeactivate: [unsavedChangesGuard],
    loadComponent: () =>
      import('./product-editor/seller-product-editor.page').then(
        (m) => m.SellerProductEditorPageComponent,
      ),
  },
  {
    path: 'products/:productId/edit',
    title: 'Edit Product',
    canDeactivate: [unsavedChangesGuard],
    loadComponent: () =>
      import('./product-editor/seller-product-editor.page').then(
        (m) => m.SellerProductEditorPageComponent,
      ),
  },
  {
    path: 'orders',
    title: 'Seller Fulfillments',
    loadComponent: () =>
      import('./orders/seller-orders.page').then((m) => m.SellerOrdersPageComponent),
  },
];
