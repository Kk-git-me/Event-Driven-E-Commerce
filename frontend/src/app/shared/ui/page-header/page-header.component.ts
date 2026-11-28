import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { LucideChevronRight } from '@lucide/angular';

export interface BreadcrumbItem {
  label: string;
  route?: string;
}

@Component({
  selector: 'app-page-header',
  imports: [RouterLink, LucideChevronRight],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      class="mb-6 flex flex-col gap-4 border-b border-border pb-5 sm:flex-row sm:items-end sm:justify-between"
    >
      <div class="min-w-0">
        @if (breadcrumbs().length > 0) {
          <nav aria-label="Breadcrumb" class="mb-2">
            <ol class="flex flex-wrap items-center gap-1.5 text-xs text-ink-muted">
              @for (crumb of breadcrumbs(); track crumb.label; let isLast = $last) {
                <li class="flex items-center gap-1.5">
                  @if (crumb.route && !isLast) {
                    <a [routerLink]="crumb.route" class="hover:text-brand-700 hover:underline">
                      {{ crumb.label }}
                    </a>
                  } @else {
                    <span [attr.aria-current]="isLast ? 'page' : null" class="font-medium text-ink">
                      {{ crumb.label }}
                    </span>
                  }
                  @if (!isLast) {
                    <svg lucideChevronRight class="h-3.5 w-3.5 text-ink-subtle"></svg>
                  }
                </li>
              }
            </ol>
          </nav>
        }
        <h1 class="text-2xl font-bold tracking-tight text-ink sm:text-3xl">{{ title() }}</h1>
        @if (subtitle()) {
          <p class="mt-1 text-sm text-ink-muted">{{ subtitle() }}</p>
        }
      </div>
      <div class="flex shrink-0 flex-wrap items-center gap-2">
        <ng-content />
      </div>
    </div>
  `,
})
export class PageHeaderComponent {
  readonly title = input.required<string>();
  readonly subtitle = input<string | undefined>(undefined);
  readonly breadcrumbs = input<BreadcrumbItem[]>([]);
}
