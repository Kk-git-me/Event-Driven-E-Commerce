import { Routes } from '@angular/router';

export const AUTH_ROUTES: Routes = [
  {
    path: 'login',
    title: 'Sign In',
    loadComponent: () => import('./login/login.page').then((m) => m.LoginPageComponent),
  },
  {
    path: 'register',
    title: 'Create Account',
    loadComponent: () => import('./register/register.page').then((m) => m.RegisterPageComponent),
  },
  {
    path: 'auth/callback',
    title: 'Google Onboarding',
    loadComponent: () =>
      import('./oauth-callback/oauth-callback.page').then((m) => m.OAuthCallbackPageComponent),
  },
];
