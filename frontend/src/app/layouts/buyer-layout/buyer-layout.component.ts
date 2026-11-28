import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import {
  LucideClipboardList,
  LucideLayoutDashboard,
  LucideLogOut,
  LucideShoppingBag,
  LucideShoppingCart,
  LucideStore,
} from '@lucide/angular';
import { AuthService } from '../../core/auth/auth.service';
import { PLATFORM_CONFIG } from '../../core/config/app-config';
import { CartService } from '../../features/cart/data-access/cart.service';

@Component({
  selector: 'app-buyer-layout',
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    LucideShoppingBag,
    LucideLayoutDashboard,
    LucideShoppingCart,
    LucideClipboardList,
    LucideStore,
    LucideLogOut,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="flex min-h-screen flex-col bg-surface-muted text-ink">
      <header class="border-b border-border bg-surface">
        <div
          class="mx-auto flex max-w-7xl items-center justify-between gap-3 px-4 py-3.5 sm:px-6 lg:px-8"
        >
          <a routerLink="/" class="flex items-center gap-2.5 font-semibold text-ink">
            <span
              class="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-brand-600 text-white"
            >
              <svg lucideShoppingBag class="h-4 w-4"></svg>
            </span>
            <span>{{ config.appName }}</span>
          </a>

          <div class="flex items-center gap-2">
            <a
              routerLink="/products"
              class="inline-flex items-center gap-1.5 rounded-lg border border-border px-3 py-1.5 text-xs font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
            >
              <svg lucideStore class="h-3.5 w-3.5"></svg>
              Continue Shopping
            </a>
            <button
              type="button"
              (click)="signOut()"
              class="inline-flex items-center gap-1.5 rounded-lg border border-border px-3 py-1.5 text-xs font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
            >
              <svg lucideLogOut class="h-3.5 w-3.5"></svg>
              Sign out
            </button>
          </div>
        </div>
      </header>

      <div
        class="mx-auto grid w-full max-w-7xl flex-1 gap-6 px-4 py-8 sm:px-6 lg:grid-cols-[220px_1fr] lg:px-8"
      >
        <aside aria-label="Buyer account navigation">
          <nav class="flex gap-2 overflow-x-auto pb-2 lg:flex-col lg:gap-1 lg:pb-0">
            <a
              routerLink="/account"
              routerLinkActive="bg-brand-50 text-brand-700 font-semibold"
              [routerLinkActiveOptions]="{ exact: true }"
              class="inline-flex shrink-0 items-center gap-2 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
            >
              <svg lucideLayoutDashboard class="h-4 w-4"></svg>
              Account Overview
            </a>
            <a
              routerLink="/cart"
              routerLinkActive="bg-brand-50 text-brand-700 font-semibold"
              class="inline-flex shrink-0 items-center justify-between gap-2 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
            >
              <span class="inline-flex items-center gap-2">
                <svg lucideShoppingCart class="h-4 w-4"></svg>
                Shopping Cart
              </span>
              @if (cartService.itemCount() > 0) {
                <span class="rounded-full bg-brand-600 px-2 py-0.5 text-[11px] text-white">
                  {{ cartService.itemCount() }}
                </span>
              }
            </a>
            <a
              routerLink="/account/orders"
              routerLinkActive="bg-brand-50 text-brand-700 font-semibold"
              class="inline-flex shrink-0 items-center gap-2 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
            >
              <svg lucideClipboardList class="h-4 w-4"></svg>
              Order History
            </a>
          </nav>
        </aside>

        <main id="main-content" class="min-w-0">
          <router-outlet />
        </main>
      </div>
    </div>
  `,
})
export class BuyerLayoutComponent {
  protected readonly config = inject(PLATFORM_CONFIG);
  protected readonly cartService = inject(CartService);
  private readonly authService = inject(AuthService);

  protected signOut(): void {
    this.authService.logout('/').subscribe();
  }
}
