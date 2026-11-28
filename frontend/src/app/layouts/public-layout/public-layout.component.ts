import { ChangeDetectionStrategy, Component, HostListener, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import {
  LucideClipboardList,
  LucideLogIn,
  LucideLogOut,
  LucideMenu,
  LucidePackage,
  LucideShoppingBag,
  LucideShoppingCart,
  LucideStore,
  LucideUser,
  LucideX,
} from '@lucide/angular';
import { AuthService } from '../../core/auth/auth.service';
import { PLATFORM_CONFIG } from '../../core/config/app-config';
import { CartService } from '../../features/cart/data-access/cart.service';

@Component({
  selector: 'app-public-layout',
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    LucideShoppingBag,
    LucideShoppingCart,
    LucidePackage,
    LucideClipboardList,
    LucideMenu,
    LucideX,
    LucideUser,
    LucideStore,
    LucideLogIn,
    LucideLogOut,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="flex min-h-screen flex-col bg-surface-muted text-ink">
      <header class="sticky top-0 z-30 border-b border-border bg-surface/95 backdrop-blur-xs">
        <div
          class="mx-auto flex max-w-7xl items-center justify-between gap-4 px-4 py-3.5 sm:px-6 lg:px-8"
        >
          <a routerLink="/" class="flex items-center gap-2.5 font-semibold tracking-tight text-ink">
            <span
              class="inline-flex h-9 w-9 items-center justify-center rounded-lg bg-brand-600 text-white"
            >
              <svg lucideShoppingBag class="h-5 w-5"></svg>
            </span>
            <span class="text-lg">{{ config.appName }}</span>
          </a>

          <nav aria-label="Primary navigation" class="hidden items-center gap-5 md:flex">
            <a
              routerLink="/"
              routerLinkActive="text-brand-700 font-semibold"
              [routerLinkActiveOptions]="{ exact: true }"
              class="text-sm font-medium text-ink-muted transition-colors hover:text-ink"
            >
              Storefront
            </a>
            <a
              routerLink="/products"
              routerLinkActive="text-brand-700 font-semibold"
              class="inline-flex items-center gap-1.5 text-sm font-medium text-ink-muted transition-colors hover:text-ink"
            >
              <svg lucidePackage class="h-4 w-4"></svg>
              Catalogue
            </a>

            @if (!authService.isSeller()) {
              <a
                routerLink="/cart"
                routerLinkActive="text-brand-700 font-semibold"
                class="inline-flex items-center gap-1.5 text-sm font-medium text-ink-muted transition-colors hover:text-ink"
              >
                <svg lucideShoppingCart class="h-4 w-4"></svg>
                <span>Cart</span>
                @if (cartService.itemCount() > 0) {
                  <span
                    class="inline-flex min-w-5 items-center justify-center rounded-full bg-brand-600 px-1.5 py-0.5 text-[11px] font-semibold text-white"
                  >
                    {{ cartService.itemCount() }}
                  </span>
                }
              </a>
            }

            @if (authService.isAuthenticated()) {
              @if (authService.isBuyer()) {
                <a
                  routerLink="/account/orders"
                  routerLinkActive="text-brand-700 font-semibold"
                  class="inline-flex items-center gap-1.5 text-sm font-medium text-ink-muted transition-colors hover:text-ink"
                >
                  <svg lucideClipboardList class="h-4 w-4"></svg>
                  Orders
                </a>
                <a
                  routerLink="/account"
                  routerLinkActive="text-brand-700 font-semibold"
                  class="inline-flex items-center gap-1.5 text-sm font-medium text-ink-muted transition-colors hover:text-ink"
                >
                  <svg lucideUser class="h-4 w-4"></svg>
                  Buyer Portal
                </a>
              }

              @if (authService.isSeller()) {
                <a
                  routerLink="/seller"
                  routerLinkActive="text-brand-700 font-semibold"
                  class="inline-flex items-center gap-1.5 text-sm font-medium text-ink-muted transition-colors hover:text-ink"
                >
                  <svg lucideStore class="h-4 w-4"></svg>
                  Seller Hub
                </a>
              }

              <button
                type="button"
                (click)="signOut()"
                class="inline-flex items-center gap-1.5 rounded-lg border border-border px-3 py-1.5 text-xs font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
              >
                <svg lucideLogOut class="h-3.5 w-3.5"></svg>
                Sign out
              </button>
            } @else {
              <a
                routerLink="/login"
                routerLinkActive="text-brand-700 font-semibold"
                class="inline-flex items-center gap-1.5 text-sm font-medium text-ink-muted transition-colors hover:text-ink"
              >
                <svg lucideLogIn class="h-4 w-4"></svg>
                Sign in
              </a>
              <a
                routerLink="/register"
                class="rounded-lg bg-brand-600 px-3.5 py-1.5 text-xs font-semibold text-white transition-colors hover:bg-brand-700"
              >
                Create account
              </a>
            }
          </nav>

          <button
            type="button"
            (click)="toggleMobileMenu()"
            [attr.aria-expanded]="mobileMenuOpen()"
            aria-controls="public-mobile-nav"
            aria-label="Toggle navigation menu"
            class="inline-flex items-center justify-center rounded-lg border border-border p-2 text-ink-muted hover:bg-surface-subtle hover:text-ink md:hidden"
          >
            @if (mobileMenuOpen()) {
              <svg lucideX class="h-5 w-5"></svg>
            } @else {
              <svg lucideMenu class="h-5 w-5"></svg>
            }
          </button>
        </div>

        @if (mobileMenuOpen()) {
          <nav
            id="public-mobile-nav"
            aria-label="Mobile navigation"
            class="border-t border-border bg-surface px-4 py-3 md:hidden"
          >
            <ul class="space-y-1">
              <li>
                <a
                  routerLink="/"
                  (click)="closeMobileMenu()"
                  routerLinkActive="bg-brand-50 text-brand-700"
                  [routerLinkActiveOptions]="{ exact: true }"
                  class="block rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
                >
                  Storefront
                </a>
              </li>
              <li>
                <a
                  routerLink="/products"
                  (click)="closeMobileMenu()"
                  routerLinkActive="bg-brand-50 text-brand-700"
                  class="flex items-center gap-2 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
                >
                  <svg lucidePackage class="h-4 w-4"></svg>
                  Catalogue
                </a>
              </li>
              @if (!authService.isSeller()) {
                <li>
                  <a
                    routerLink="/cart"
                    (click)="closeMobileMenu()"
                    routerLinkActive="bg-brand-50 text-brand-700"
                    class="flex items-center justify-between rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
                  >
                    <span class="flex items-center gap-2">
                      <svg lucideShoppingCart class="h-4 w-4"></svg>
                      Cart
                    </span>
                    @if (cartService.itemCount() > 0) {
                      <span
                        class="rounded-full bg-brand-600 px-2 py-0.5 text-xs font-semibold text-white"
                      >
                        {{ cartService.itemCount() }}
                      </span>
                    }
                  </a>
                </li>
              }

              @if (authService.isAuthenticated()) {
                @if (authService.isBuyer()) {
                  <li>
                    <a
                      routerLink="/account"
                      (click)="closeMobileMenu()"
                      routerLinkActive="bg-brand-50 text-brand-700"
                      class="flex items-center gap-2 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
                    >
                      <svg lucideUser class="h-4 w-4"></svg>
                      Buyer Portal
                    </a>
                  </li>
                  <li>
                    <a
                      routerLink="/account/orders"
                      (click)="closeMobileMenu()"
                      routerLinkActive="bg-brand-50 text-brand-700"
                      class="flex items-center gap-2 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
                    >
                      <svg lucideClipboardList class="h-4 w-4"></svg>
                      Orders
                    </a>
                  </li>
                }
                @if (authService.isSeller()) {
                  <li>
                    <a
                      routerLink="/seller"
                      (click)="closeMobileMenu()"
                      routerLinkActive="bg-brand-50 text-brand-700"
                      class="flex items-center gap-2 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
                    >
                      <svg lucideStore class="h-4 w-4"></svg>
                      Seller Hub
                    </a>
                  </li>
                }
                <li>
                  <button
                    type="button"
                    (click)="signOut()"
                    class="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
                  >
                    <svg lucideLogOut class="h-4 w-4"></svg>
                    Sign out
                  </button>
                </li>
              } @else {
                <li>
                  <a
                    routerLink="/login"
                    (click)="closeMobileMenu()"
                    routerLinkActive="bg-brand-50 text-brand-700"
                    class="flex items-center gap-2 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
                  >
                    <svg lucideLogIn class="h-4 w-4"></svg>
                    Sign in
                  </a>
                </li>
                <li>
                  <a
                    routerLink="/register"
                    (click)="closeMobileMenu()"
                    routerLinkActive="bg-brand-50 text-brand-700"
                    class="block rounded-lg px-3 py-2 text-sm font-semibold text-brand-700 hover:bg-brand-50"
                  >
                    Create account
                  </a>
                </li>
              }
            </ul>
          </nav>
        }
      </header>

      <main id="main-content" class="flex-1">
        <router-outlet />
      </main>

      <footer class="border-t border-border bg-surface">
        <div
          class="mx-auto flex max-w-7xl flex-col gap-3 px-4 py-6 text-xs text-ink-muted sm:flex-row sm:items-center sm:justify-between sm:px-6 lg:px-8"
        >
          <p>&copy; {{ currentYear }} {{ config.appName }}. Event-driven commerce platform.</p>
          <div class="flex flex-wrap items-center gap-4">
            <a routerLink="/" class="hover:text-ink">Storefront</a>
            <a routerLink="/products" class="hover:text-ink">Catalogue</a>
            @if (authService.isBuyer()) {
              <a routerLink="/account" class="hover:text-ink">Buyer Portal</a>
            } @else if (authService.isSeller()) {
              <a routerLink="/seller" class="hover:text-ink">Seller Hub</a>
            } @else {
              <a routerLink="/login" class="hover:text-ink">Sign in</a>
            }
          </div>
        </div>
      </footer>
    </div>
  `,
})
export class PublicLayoutComponent {
  protected readonly config = inject(PLATFORM_CONFIG);
  protected readonly authService = inject(AuthService);
  protected readonly cartService = inject(CartService);

  protected readonly mobileMenuOpen = signal(false);
  protected readonly currentYear = new Date().getFullYear();

  protected toggleMobileMenu(): void {
    this.mobileMenuOpen.update((open) => !open);
  }

  protected closeMobileMenu(): void {
    this.mobileMenuOpen.set(false);
  }

  protected signOut(): void {
    this.closeMobileMenu();
    this.authService.logout('/').subscribe();
  }

  @HostListener('document:keydown.escape')
  protected onEscape(): void {
    if (this.mobileMenuOpen()) {
      this.closeMobileMenu();
    }
  }
}
