import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { LucideArrowLeft, LucideCompass } from '@lucide/angular';

@Component({
  selector: 'app-not-found-page',
  imports: [RouterLink, LucideArrowLeft, LucideCompass],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="mx-auto flex max-w-md flex-col items-center px-4 py-16 text-center">
      <div class="w-full rounded-2xl border border-border bg-surface p-8 shadow-xs">
        <div
          class="mx-auto flex h-12 w-12 items-center justify-center rounded-full bg-brand-50 text-brand-600"
        >
          <svg lucideCompass class="h-6 w-6"></svg>
        </div>
        <p class="mt-4 text-xs font-semibold tracking-wider text-brand-600 uppercase">404</p>
        <h1 class="mt-1 text-2xl font-bold text-ink">Page not found</h1>
        <p class="mt-2 text-sm text-ink-muted">
          The page you are looking for does not exist or may have moved.
        </p>
        <a
          routerLink="/"
          class="mt-6 inline-flex items-center gap-2 rounded-lg bg-brand-600 px-4 py-2.5 text-sm font-medium text-white hover:bg-brand-700"
        >
          <svg lucideArrowLeft class="h-4 w-4"></svg>
          Back to storefront
        </a>
      </div>
    </section>
  `,
})
export class NotFoundPageComponent {}
