import { ChangeDetectionStrategy, Component, HostListener, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import {
  LucideClipboardList,
  LucideLayoutDashboard,
  LucideLogOut,
  LucideMenu,
  LucidePackage,
  LucidePlus,
  LucideShoppingBag,
  LucideStore,
  LucideX,
} from '@lucide/angular';
import { AuthService } from '../../core/auth/auth.service';
import { PLATFORM_CONFIG } from '../../core/config/app-config';

@Component({
  selector: 'app-seller-layout',
  imports: [
    RouterOutlet,
    RouterLink,
    RouterLinkActive,
    LucideStore,
    LucideLayoutDashboard,
    LucidePackage,
    LucidePlus,
    LucideClipboardList,
    LucideShoppingBag,
    LucideLogOut,
    LucideMenu,
    LucideX,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="flex min-h-screen flex-col bg-surface-muted text-ink lg:flex-row">
      <header
        class="flex items-center justify-between border-b border-border bg-surface px-4 py-3 lg:hidden"
      >
        <a routerLink="/seller" class="flex items-center gap-2 font-semibold text-ink">
          <span
            class="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-brand-700 text-white"
          >
            <svg lucideStore class="h-4 w-4"></svg>
          </span>
          <span class="text-sm">Seller Workspace</span>
        </a>
        <button
          type="button"
          (click)="toggleSidebar()"
          [attr.aria-expanded]="sidebarOpen()"
          aria-controls="seller-sidebar-nav"
          aria-label="Toggle seller navigation"
          class="rounded-lg border border-border p-2 text-ink-muted hover:bg-surface-subtle hover:text-ink"
        >
          @if (sidebarOpen()) {
            <svg lucideX class="h-5 w-5"></svg>
          } @else {
            <svg lucideMenu class="h-5 w-5"></svg>
          }
        </button>
      </header>

      <aside
        id="seller-sidebar-nav"
        aria-label="Seller workspace navigation"
        class="border-b border-border bg-surface lg:w-64 lg:shrink-0 lg:border-r lg:border-b-0"
        [class.hidden]="!sidebarOpen()"
        [class.lg:block]="true"
      >
        <div class="flex h-full flex-col justify-between p-4">
          <div>
            <a
              routerLink="/seller"
              class="hidden items-center gap-2.5 px-2 py-2 font-semibold text-ink lg:flex"
            >
              <span
                class="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-brand-700 text-white"
              >
                <svg lucideStore class="h-4 w-4"></svg>
              </span>
              <div class="min-w-0">
                <p class="truncate text-sm font-semibold">{{ config.appName }}</p>
                <p class="text-xs font-normal text-ink-muted">Seller Workspace</p>
              </div>
            </a>

            <nav class="mt-2 space-y-1 lg:mt-6">
              <a
                routerLink="/seller"
                (click)="closeSidebar()"
                routerLinkActive="bg-brand-50 text-brand-700 font-semibold"
                [routerLinkActiveOptions]="{ exact: true }"
                class="flex items-center gap-2.5 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
              >
                <svg lucideLayoutDashboard class="h-4 w-4"></svg>
                Dashboard
              </a>
              <a
                routerLink="/seller/products"
                (click)="closeSidebar()"
                routerLinkActive="bg-brand-50 text-brand-700 font-semibold"
                [routerLinkActiveOptions]="{ exact: true }"
                class="flex items-center gap-2.5 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
              >
                <svg lucidePackage class="h-4 w-4"></svg>
                Products
              </a>
              <a
                routerLink="/seller/products/new"
                (click)="closeSidebar()"
                routerLinkActive="bg-brand-50 text-brand-700 font-semibold"
                class="flex items-center gap-2.5 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
              >
                <svg lucidePlus class="h-4 w-4"></svg>
                Create Product
              </a>
              <a
                routerLink="/seller/orders"
                (click)="closeSidebar()"
                routerLinkActive="bg-brand-50 text-brand-700 font-semibold"
                class="flex items-center gap-2.5 rounded-lg px-3 py-2 text-sm font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
              >
                <svg lucideClipboardList class="h-4 w-4"></svg>
                Fulfillments
              </a>
            </nav>
          </div>

          <div class="mt-6 space-y-1 border-t border-border pt-4">
            <a
              routerLink="/"
              (click)="closeSidebar()"
              class="flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
            >
              <svg lucideShoppingBag class="h-4 w-4"></svg>
              View Public Storefront
            </a>
            <button
              type="button"
              (click)="signOut()"
              class="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-xs font-medium text-ink-muted hover:bg-surface-subtle hover:text-ink"
            >
              <svg lucideLogOut class="h-4 w-4"></svg>
              Sign out
            </button>
          </div>
        </div>
      </aside>

      <main id="main-content" class="min-w-0 flex-1 px-4 py-8 sm:px-6 lg:px-8">
        <div class="mx-auto max-w-6xl">
          <router-outlet />
        </div>
      </main>
    </div>
  `,
})
export class SellerLayoutComponent {
  protected readonly config = inject(PLATFORM_CONFIG);
  private readonly authService = inject(AuthService);
  protected readonly sidebarOpen = signal(false);

  protected toggleSidebar(): void {
    this.sidebarOpen.update((open) => !open);
  }

  protected closeSidebar(): void {
    this.sidebarOpen.set(false);
  }

  protected signOut(): void {
    this.closeSidebar();
    this.authService.logout('/').subscribe();
  }

  @HostListener('document:keydown.escape')
  protected onEscape(): void {
    if (this.sidebarOpen()) {
      this.closeSidebar();
    }
  }
}
