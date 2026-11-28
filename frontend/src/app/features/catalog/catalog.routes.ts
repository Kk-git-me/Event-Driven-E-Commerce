import { Routes } from '@angular/router';

export const CATALOG_ROUTES: Routes = [
  {
    path: '',
    title: 'Catalogue',
    loadComponent: () =>
      import('./product-list/product-list.page').then((m) => m.ProductListPageComponent),
  },
  {
    path: ':productId',
    title: 'Product Details',
    loadComponent: () =>
      import('./product-detail/product-detail.page').then((m) => m.ProductDetailPageComponent),
  },
];
