import { ChangeDetectionStrategy, Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { LucideArrowLeft, LucideShieldAlert } from '@lucide/angular';

@Component({
  selector: 'app-access-denied-page',
  imports: [RouterLink, LucideShieldAlert, LucideArrowLeft],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="mx-auto flex max-w-md flex-col items-center px-4 py-16 text-center">
      <div class="w-full rounded-2xl border border-danger-200 bg-surface p-8 shadow-xs">
        <div
          class="mx-auto flex h-12 w-12 items-center justify-center rounded-full bg-danger-50 text-danger-600"
        >
          <svg lucideShieldAlert class="h-6 w-6"></svg>
        </div>
        <p class="mt-4 text-xs font-semibold tracking-wider text-danger-600 uppercase">403</p>
        <h1 class="mt-1 text-2xl font-bold text-ink">Access denied</h1>
        <p class="mt-2 text-sm text-ink-muted">
          Your account role does not have permission to view this section.
        </p>
        <a
          routerLink="/"
          class="mt-6 inline-flex items-center gap-2 rounded-lg bg-brand-600 px-4 py-2.5 text-sm font-medium text-white hover:bg-brand-700"
        >
          <svg lucideArrowLeft class="h-4 w-4"></svg>
          Return to storefront
        </a>
      </div>
    </section>
  `,
})
export class AccessDeniedPageComponent {}
