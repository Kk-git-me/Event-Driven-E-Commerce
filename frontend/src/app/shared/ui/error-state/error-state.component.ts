import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { LucideCircleAlert, LucideRefreshCw } from '@lucide/angular';
import { AppButtonComponent } from '../button/button.component';

@Component({
  selector: 'app-error-state',
  imports: [LucideCircleAlert, LucideRefreshCw, AppButtonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div role="alert" class="rounded-2xl border border-danger-200 bg-danger-50 p-6 text-danger-700">
      <div class="flex items-start gap-3">
        <svg lucideCircleAlert class="mt-0.5 h-5 w-5 shrink-0 text-danger-600"></svg>
        <div class="min-w-0 flex-1">
          <h2 class="text-sm font-semibold text-ink">{{ title() }}</h2>
          <p class="mt-1 text-sm text-ink-muted">{{ message() }}</p>
          @if (correlationId()) {
            <p class="mt-2 font-mono text-xs text-ink-subtle">Ref: {{ correlationId() }}</p>
          }
          @if (showRetry()) {
            <div class="mt-4">
              <app-button variant="secondary" size="sm" (click)="retry.emit()">
                <svg lucideRefreshCw class="h-3.5 w-3.5"></svg>
                {{ retryLabel() }}
              </app-button>
            </div>
          }
        </div>
      </div>
    </div>
  `,
})
export class ErrorStateComponent {
  readonly title = input<string>('Unable to load data');
  readonly message = input.required<string>();
  readonly correlationId = input<string | undefined>(undefined);
  readonly retryLabel = input<string>('Try again');
  readonly showRetry = input<boolean>(true);

  readonly retry = output<void>();
}
