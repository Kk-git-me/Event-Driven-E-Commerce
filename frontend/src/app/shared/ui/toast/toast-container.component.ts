import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import {
  LucideCircleAlert,
  LucideCircleCheck,
  LucideInfo,
  LucideTriangleAlert,
  LucideX,
} from '@lucide/angular';
import { ToastService, ToastTone } from './toast.service';

const TONE_CLASSES: Record<ToastTone, string> = {
  info: 'border-info-200 bg-surface text-ink',
  success: 'border-success-200 bg-surface text-ink',
  warning: 'border-warning-200 bg-surface text-ink',
  error: 'border-danger-200 bg-danger-50 text-ink',
};

@Component({
  selector: 'app-toast-container',
  imports: [LucideCircleCheck, LucideCircleAlert, LucideTriangleAlert, LucideInfo, LucideX],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      aria-live="polite"
      aria-atomic="false"
      class="pointer-events-none fixed right-4 bottom-4 z-50 flex w-full max-w-sm flex-col gap-2.5 sm:top-4 sm:bottom-auto"
    >
      @for (toast of toastService.toasts(); track toast.id) {
        <div
          role="status"
          class="pointer-events-auto flex items-start gap-3 rounded-xl border p-4 shadow-lg"
          [class]="toneClass(toast.tone)"
        >
          @switch (toast.tone) {
            @case ('success') {
              <svg lucideCircleCheck class="mt-0.5 h-5 w-5 shrink-0 text-success-600"></svg>
            }
            @case ('error') {
              <svg lucideCircleAlert class="mt-0.5 h-5 w-5 shrink-0 text-danger-600"></svg>
            }
            @case ('warning') {
              <svg lucideTriangleAlert class="mt-0.5 h-5 w-5 shrink-0 text-warning-600"></svg>
            }
            @default {
              <svg lucideInfo class="mt-0.5 h-5 w-5 shrink-0 text-info-600"></svg>
            }
          }

          <div class="min-w-0 flex-1">
            <p class="text-sm font-semibold text-ink">{{ toast.title }}</p>
            @if (toast.message) {
              <p class="mt-0.5 text-xs text-ink-muted">{{ toast.message }}</p>
            }
          </div>

          <button
            type="button"
            (click)="toastService.dismiss(toast.id)"
            aria-label="Dismiss notification"
            class="rounded-md p-1 text-ink-subtle hover:bg-surface-subtle hover:text-ink"
          >
            <svg lucideX class="h-4 w-4"></svg>
          </button>
        </div>
      }
    </div>
  `,
})
export class ToastContainerComponent {
  protected readonly toastService = inject(ToastService);

  protected toneClass(tone: ToastTone): string {
    return TONE_CLASSES[tone];
  }
}
