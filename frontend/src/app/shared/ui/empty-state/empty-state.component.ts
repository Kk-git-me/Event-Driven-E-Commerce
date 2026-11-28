import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { LucideInbox } from '@lucide/angular';

@Component({
  selector: 'app-empty-state',
  imports: [LucideInbox],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      class="flex flex-col items-center justify-center rounded-2xl border border-dashed border-border-strong bg-surface px-6 py-12 text-center"
    >
      <div
        class="flex h-12 w-12 items-center justify-center rounded-full bg-surface-subtle text-ink-muted"
      >
        <svg lucideInbox class="h-6 w-6"></svg>
      </div>
      <h2 class="mt-4 text-base font-semibold text-ink">{{ title() }}</h2>
      @if (description()) {
        <p class="mt-1.5 max-w-md text-sm text-ink-muted">{{ description() }}</p>
      }
      <div class="mt-5">
        <ng-content />
      </div>
    </div>
  `,
})
export class EmptyStateComponent {
  readonly title = input.required<string>();
  readonly description = input<string | undefined>(undefined);
}
