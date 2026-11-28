import { Routes } from '@angular/router';
import { authGuard } from './core/auth/auth.guard';
import { roleGuard } from './core/auth/role.guard';
import { PublicLayoutComponent } from './layouts/public-layout/public-layout.component';

export const routes: Routes = [
  {
    path: 'login',
    loadComponent: () =>
      import('./layouts/auth-layout/auth-layout.component').then((m) => m.AuthLayoutComponent),
    children: [
      {
        path: '',
        title: 'Sign In',
        loadComponent: () =>
          import('./features/auth/login/login.page').then((m) => m.LoginPageComponent),
      },
    ],
  },
  {
    path: 'register',
    loadComponent: () =>
      import('./layouts/auth-layout/auth-layout.component').then((m) => m.AuthLayoutComponent),
    children: [
      {
        path: '',
        title: 'Create Account',
        loadComponent: () =>
          import('./features/auth/register/register.page').then((m) => m.RegisterPageComponent),
      },
    ],
  },
  {
    path: 'auth/callback',
    loadComponent: () =>
      import('./layouts/auth-layout/auth-layout.component').then((m) => m.AuthLayoutComponent),
    children: [
      {
        path: '',
        title: 'Google Onboarding',
        loadComponent: () =>
          import('./features/auth/oauth-callback/oauth-callback.page').then(
            (m) => m.OAuthCallbackPageComponent,
          ),
      },
    ],
  },
  {
    path: 'account',
    loadComponent: () =>
      import('./layouts/buyer-layout/buyer-layout.component').then((m) => m.BuyerLayoutComponent),
    canActivate: [authGuard, roleGuard(['BUYER'])],
    children: [
      {
        path: '',
        title: 'Buyer Account',
        loadComponent: () =>
          import('./features/buyer/dashboard/buyer-dashboard.page').then(
            (m) => m.BuyerDashboardPageComponent,
          ),
      },
      {
        path: 'orders',
        loadChildren: () => import('./features/orders/orders.routes').then((m) => m.ORDERS_ROUTES),
      },
    ],
  },
  {
    path: 'seller',
    loadComponent: () =>
      import('./layouts/seller-layout/seller-layout.component').then(
        (m) => m.SellerLayoutComponent,
      ),
    canActivate: [authGuard, roleGuard(['SELLER'])],
    loadChildren: () => import('./features/seller/seller.routes').then((m) => m.SELLER_ROUTES),
  },
  {
    path: '',
    component: PublicLayoutComponent,
    children: [
      {
        path: '',
        title: 'Home',
        loadComponent: () => import('./features/home/home.page').then((m) => m.HomePageComponent),
      },
      {
        path: 'products',
        loadChildren: () =>
          import('./features/catalog/catalog.routes').then((m) => m.CATALOG_ROUTES),
      },
      {
        path: 'cart',
        title: 'Shopping Cart',
        canActivate: [authGuard, roleGuard(['BUYER'])],
        loadComponent: () => import('./features/cart/cart.page').then((m) => m.CartPageComponent),
      },
      {
        path: 'checkout',
        title: 'Checkout',
        canActivate: [authGuard, roleGuard(['BUYER'])],
        loadComponent: () =>
          import('./features/checkout/checkout.page').then((m) => m.CheckoutPageComponent),
      },
      {
        path: 'access-denied',
        title: 'Access Denied',
        loadComponent: () =>
          import('./features/access-denied/access-denied.page').then(
            (m) => m.AccessDeniedPageComponent,
          ),
      },
      {
        path: '**',
        title: 'Page Not Found',
        loadComponent: () =>
          import('./features/not-found/not-found.page').then((m) => m.NotFoundPageComponent),
      },
    ],
  },
];
