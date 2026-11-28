import { ChangeDetectionStrategy, Component, input } from '@angular/core';

@Component({
  selector: 'app-form-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="space-y-1.5">
      <label [for]="forId() ?? null" class="block text-sm font-medium text-ink">
        {{ label() }}
        @if (required()) {
          <span class="text-danger-600" aria-hidden="true">*</span>
          <span class="sr-only">(required)</span>
        }
      </label>

      <ng-content />

      @if (error()) {
        <p role="alert" class="text-xs font-medium text-danger-600">
          {{ error() }}
        </p>
      } @else if (hint()) {
        <p class="text-xs text-ink-muted">{{ hint() }}</p>
      }
    </div>
  `,
})
export class FormFieldComponent {
  readonly label = input.required<string>();
  readonly forId = input<string | undefined>(undefined);
  readonly required = input<boolean>(false);
  readonly hint = input<string | undefined>(undefined);
  readonly error = input<string | undefined>(undefined);
}
