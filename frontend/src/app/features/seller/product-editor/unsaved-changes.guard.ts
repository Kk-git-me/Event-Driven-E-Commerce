import { inject } from '@angular/core';
import { CanDeactivateFn } from '@angular/router';
import { ConfirmDialogService } from '../../../shared/ui/dialog/confirm-dialog.service';

export interface HasUnsavedChanges {
  hasUnsavedChanges(): boolean;
}

export const unsavedChangesGuard: CanDeactivateFn<HasUnsavedChanges> = (component) => {
  if (!component.hasUnsavedChanges()) {
    return true;
  }

  const dialog = inject(ConfirmDialogService);
  return dialog.confirm({
    title: 'Discard unsaved changes?',
    message: 'You have unsaved product changes. Leaving this page will discard them.',
    confirmLabel: 'Leave page',
    cancelLabel: 'Keep editing',
    destructive: true,
  });
};
