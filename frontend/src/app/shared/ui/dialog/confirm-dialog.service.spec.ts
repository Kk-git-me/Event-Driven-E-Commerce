import { OverlayContainer } from '@angular/cdk/overlay';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom } from 'rxjs';
import { ConfirmDialogService } from './confirm-dialog.service';

describe('ConfirmDialogService', () => {
  let service: ConfirmDialogService;
  let overlayContainer: OverlayContainer;
  let appRef: ApplicationRef;

  beforeEach(() => {
    TestBed.configureTestingModule({});
    service = TestBed.inject(ConfirmDialogService);
    overlayContainer = TestBed.inject(OverlayContainer);
    appRef = TestBed.inject(ApplicationRef);
  });

  afterEach(() => {
    overlayContainer.ngOnDestroy();
  });

  it('opens an accessible alertdialog and resolves true on confirm', async () => {
    const resultPromise = firstValueFrom(
      service.confirm({
        title: 'Archive Product',
        message: 'Are you sure you want to archive this listing?',
        confirmLabel: 'Archive',
        destructive: true,
      }),
    );

    appRef.tick();

    const containerEl = overlayContainer.getContainerElement();
    const dialogEl = containerEl.querySelector('[role="alertdialog"]');
    expect(dialogEl).toBeTruthy();
    expect(dialogEl?.textContent).toContain('Archive Product');

    const buttons = Array.from(
      containerEl.querySelectorAll('app-button button'),
    ) as HTMLButtonElement[];
    const confirmBtn = buttons.find((b) => b.textContent?.includes('Archive'));
    expect(confirmBtn).toBeTruthy();
    confirmBtn?.click();
    appRef.tick();

    await expect(resultPromise).resolves.toBe(true);
  });

  it('resolves false on cancel', async () => {
    const resultPromise = firstValueFrom(
      service.confirm({
        title: 'Clear Cart',
        message: 'Remove all items?',
        cancelLabel: 'Keep Items',
      }),
    );

    appRef.tick();

    const containerEl = overlayContainer.getContainerElement();
    const buttons = Array.from(
      containerEl.querySelectorAll('app-button button'),
    ) as HTMLButtonElement[];
    const cancelBtn = buttons.find((b) => b.textContent?.includes('Keep Items'));
    expect(cancelBtn).toBeTruthy();
    cancelBtn?.click();
    appRef.tick();

    await expect(resultPromise).resolves.toBe(false);
  });
});
