import { A11yModule } from '@angular/cdk/a11y';
import { DIALOG_DATA, DialogRef } from '@angular/cdk/dialog';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { LucideTriangleAlert, LucideX } from '@lucide/angular';
import { AppButtonComponent, ButtonVariant } from '../button/button.component';

export interface ConfirmDialogData {
  title: string;
  message: string;
  confirmLabel?: string;
  cancelLabel?: string;
  destructive?: boolean;
}

@Component({
  selector: 'app-confirm-dialog',
  imports: [A11yModule, LucideTriangleAlert, LucideX, AppButtonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      cdkTrapFocus
      cdkTrapFocusAutoCapture
      class="w-full max-w-md rounded-2xl border border-border bg-surface p-6 shadow-xl"
    >
      <div class="flex items-start justify-between gap-4">
        <div class="flex items-start gap-3">
          @if (data.destructive) {
            <span
              class="inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-full bg-danger-50 text-danger-600"
            >
              <svg lucideTriangleAlert class="h-5 w-5"></svg>
            </span>
          }
          <div>
            <h2 id="confirm-dialog-title" class="text-base font-semibold text-ink">
              {{ data.title }}
            </h2>
            <p id="confirm-dialog-desc" class="mt-1.5 text-sm text-ink-muted">
              {{ data.message }}
            </p>
          </div>
        </div>

        <button
          type="button"
          (click)="close(false)"
          aria-label="Close dialog"
          class="rounded-md p-1 text-ink-subtle hover:bg-surface-subtle hover:text-ink"
        >
          <svg lucideX class="h-4 w-4"></svg>
        </button>
      </div>

      <div class="mt-6 flex flex-wrap justify-end gap-2">
        <app-button variant="secondary" size="sm" (click)="close(false)">
          {{ data.cancelLabel ?? 'Cancel' }}
        </app-button>
        <app-button [variant]="confirmVariant" size="sm" (click)="close(true)">
          {{ data.confirmLabel ?? 'Confirm' }}
        </app-button>
      </div>
    </div>
  `,
})
export class ConfirmDialogComponent {
  protected readonly data = inject<ConfirmDialogData>(DIALOG_DATA);
  private readonly dialogRef = inject(DialogRef<boolean>);

  protected get confirmVariant(): ButtonVariant {
    return this.data.destructive ? 'destructive' : 'primary';
  }

  protected close(confirmed: boolean): void {
    this.dialogRef.close(confirmed);
  }
}
