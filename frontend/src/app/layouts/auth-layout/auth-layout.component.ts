import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink, RouterOutlet } from '@angular/router';
import { LucideArrowLeft, LucideShoppingBag } from '@lucide/angular';
import { PLATFORM_CONFIG } from '../../core/config/app-config';

@Component({
  selector: 'app-auth-layout',
  imports: [RouterOutlet, RouterLink, LucideShoppingBag, LucideArrowLeft],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="flex min-h-screen flex-col bg-surface-muted px-4 py-8 sm:px-6 lg:px-8">
      <header class="mx-auto flex w-full max-w-md items-center justify-between">
        <a routerLink="/" class="flex items-center gap-2 font-semibold text-ink">
          <span
            class="inline-flex h-8 w-8 items-center justify-center rounded-lg bg-brand-600 text-white"
          >
            <svg lucideShoppingBag class="h-4 w-4"></svg>
          </span>
          <span>{{ config.appName }}</span>
        </a>
        <a
          routerLink="/"
          class="inline-flex items-center gap-1 text-xs font-medium text-ink-muted hover:text-ink"
        >
          <svg lucideArrowLeft class="h-3.5 w-3.5"></svg>
          Storefront
        </a>
      </header>

      <main id="main-content" class="mx-auto my-auto w-full max-w-md py-8">
        <div class="rounded-2xl border border-border bg-surface p-6 shadow-xs sm:p-8">
          <router-outlet />
        </div>
      </main>

      <footer class="mx-auto w-full max-w-md text-center text-xs text-ink-subtle">
        Protected by {{ config.appName }} Identity Service
      </footer>
    </div>
  `,
})
export class AuthLayoutComponent {
  protected readonly config = inject(PLATFORM_CONFIG);
}
