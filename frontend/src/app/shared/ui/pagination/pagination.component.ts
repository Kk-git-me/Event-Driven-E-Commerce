import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { LucideChevronLeft, LucideChevronRight } from '@lucide/angular';

@Component({
  selector: 'app-pagination',
  imports: [LucideChevronLeft, LucideChevronRight],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (totalPages() > 1) {
      <nav
        aria-label="Pagination"
        class="flex flex-wrap items-center justify-between gap-4 border-t border-border pt-4"
      >
        <p class="text-sm text-ink-muted">
          Page <span class="font-semibold text-ink">{{ page() + 1 }}</span> of
          <span class="font-semibold text-ink">{{ totalPages() }}</span>
          @if (totalElements() > 0) {
            <span>({{ totalElements() }} items)</span>
          }
        </p>

        <div class="flex items-center gap-2">
          <button
            type="button"
            [disabled]="!canGoPrev()"
            (click)="goToPage(page() - 1)"
            class="inline-flex items-center gap-1 rounded-lg border border-border bg-surface px-3 py-1.5 text-sm font-medium text-ink transition-colors hover:bg-surface-subtle disabled:cursor-not-allowed disabled:opacity-50"
          >
            <svg lucideChevronLeft class="h-4 w-4"></svg>
            Previous
          </button>

          <button
            type="button"
            [disabled]="!canGoNext()"
            (click)="goToPage(page() + 1)"
            class="inline-flex items-center gap-1 rounded-lg border border-border bg-surface px-3 py-1.5 text-sm font-medium text-ink transition-colors hover:bg-surface-subtle disabled:cursor-not-allowed disabled:opacity-50"
          >
            Next
            <svg lucideChevronRight class="h-4 w-4"></svg>
          </button>
        </div>
      </nav>
    }
  `,
})
export class PaginationComponent {
  readonly page = input.required<number>();
  readonly totalPages = input.required<number>();
  readonly totalElements = input<number>(0);

  readonly pageChange = output<number>();

  protected readonly canGoPrev = computed(() => this.page() > 0);
  protected readonly canGoNext = computed(() => this.page() + 1 < this.totalPages());

  protected goToPage(targetPage: number): void {
    if (targetPage >= 0 && targetPage < this.totalPages() && targetPage !== this.page()) {
      this.pageChange.emit(targetPage);
    }
  }
}
