import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { getStatusDisplay } from '../../models/status-maps';

@Component({
  selector: 'app-status-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <span
      class="inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-xs font-medium"
      [class]="display().badgeClasses"
    >
      <span
        class="h-1.5 w-1.5 rounded-full"
        [class]="display().dotClasses"
        aria-hidden="true"
      ></span>
      <span>{{ labelOverride() ?? display().label }}</span>
    </span>
  `,
})
export class StatusBadgeComponent {
  readonly status = input.required<string>();
  readonly labelOverride = input<string | undefined>(undefined);

  protected readonly display = computed(() => getStatusDisplay(this.status()));
}
