import { Routes } from '@angular/router';

export const ORDERS_ROUTES: Routes = [
  {
    path: '',
    title: 'Order History',
    loadComponent: () =>
      import('./order-list/order-list.page').then((m) => m.OrderListPageComponent),
  },
  {
    path: ':orderId',
    title: 'Order Details',
    loadComponent: () =>
      import('./order-detail/order-detail.page').then((m) => m.OrderDetailPageComponent),
  },
];
