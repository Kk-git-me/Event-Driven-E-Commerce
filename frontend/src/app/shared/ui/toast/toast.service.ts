import { Injectable, signal } from '@angular/core';

export type ToastTone = 'info' | 'success' | 'warning' | 'error';

export interface ToastMessage {
  id: string;
  title: string;
  message?: string;
  tone: ToastTone;
}

@Injectable({ providedIn: 'root' })
export class ToastService {
  private readonly _toasts = signal<ToastMessage[]>([]);
  readonly toasts = this._toasts.asReadonly();

  show(toast: Omit<ToastMessage, 'id'>, durationMs = 5000): string {
    const id = `toast-${Date.now()}-${Math.random().toString(36).slice(2, 7)}`;
    this._toasts.update((current) => [...current, { ...toast, id }]);

    if (durationMs > 0) {
      globalThis.setTimeout(() => this.dismiss(id), durationMs);
    }

    return id;
  }

  success(title: string, message?: string): string {
    return this.show({ title, message, tone: 'success' });
  }

  error(title: string, message?: string): string {
    return this.show({ title, message, tone: 'error' }, 7000);
  }

  warning(title: string, message?: string): string {
    return this.show({ title, message, tone: 'warning' });
  }

  info(title: string, message?: string): string {
    return this.show({ title, message, tone: 'info' });
  }

  dismiss(id: string): void {
    this._toasts.update((current) => current.filter((t) => t.id !== id));
  }
}
