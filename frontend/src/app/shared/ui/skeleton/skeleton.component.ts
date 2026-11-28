import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

@Component({
  selector: 'app-skeleton',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div role="status" aria-live="polite" class="space-y-3">
      <span class="sr-only">Loading content...</span>
      @switch (shape()) {
        @case ('card') {
          <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            @for (item of items(); track item) {
              <div class="rounded-xl border border-border bg-surface p-4">
                <div class="h-44 w-full animate-pulse rounded-lg bg-surface-subtle"></div>
                <div class="mt-4 h-4 w-3/4 animate-pulse rounded bg-surface-subtle"></div>
                <div class="mt-2 h-3 w-1/2 animate-pulse rounded bg-surface-subtle"></div>
                <div class="mt-4 h-8 w-full animate-pulse rounded-lg bg-surface-subtle"></div>
              </div>
            }
          </div>
        }
        @case ('row') {
          @for (item of items(); track item) {
            <div
              class="flex items-center justify-between gap-4 rounded-xl border border-border bg-surface p-4"
            >
              <div class="flex-1 space-y-2">
                <div class="h-4 w-1/3 animate-pulse rounded bg-surface-subtle"></div>
                <div class="h-3 w-1/2 animate-pulse rounded bg-surface-subtle"></div>
              </div>
              <div class="h-6 w-20 animate-pulse rounded-full bg-surface-subtle"></div>
            </div>
          }
        }
        @default {
          @for (item of items(); track item) {
            <div class="h-4 w-full animate-pulse rounded bg-surface-subtle"></div>
          }
        }
      }
    </div>
  `,
})
export class SkeletonComponent {
  readonly shape = input<'text' | 'card' | 'row'>('text');
  readonly count = input<number>(3);

  protected readonly items = computed(() =>
    Array.from({ length: Math.max(1, this.count()) }, (_, idx) => idx),
  );
}
