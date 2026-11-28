import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { LucideLoaderCircle } from '@lucide/angular';

export type ButtonVariant = 'primary' | 'secondary' | 'tertiary' | 'destructive';
export type ButtonSize = 'sm' | 'md' | 'lg';

const VARIANT_CLASSES: Record<ButtonVariant, string> = {
  primary: 'bg-brand-600 text-white hover:bg-brand-700 border-transparent shadow-xs',
  secondary: 'bg-surface text-ink border-border hover:bg-surface-subtle shadow-xs',
  tertiary: 'bg-transparent text-brand-700 border-transparent hover:bg-brand-50',
  destructive: 'bg-danger-600 text-white hover:bg-danger-700 border-transparent shadow-xs',
};

const SIZE_CLASSES: Record<ButtonSize, string> = {
  sm: 'px-3 py-1.5 text-xs rounded-lg gap-1.5',
  md: 'px-4 py-2 text-sm rounded-lg gap-2',
  lg: 'px-5 py-2.5 text-base rounded-xl gap-2',
};

@Component({
  selector: 'app-button',
  imports: [LucideLoaderCircle],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button
      [type]="type()"
      [disabled]="disabled() || loading()"
      [attr.aria-label]="ariaLabel() ?? null"
      [attr.aria-busy]="loading() ? 'true' : null"
      [class]="buttonClasses()"
    >
      @if (loading()) {
        <svg lucideLoaderCircle class="h-4 w-4 animate-spin"></svg>
      }
      <ng-content />
    </button>
  `,
})
export class AppButtonComponent {
  readonly variant = input<ButtonVariant>('primary');
  readonly size = input<ButtonSize>('md');
  readonly type = input<'button' | 'submit' | 'reset'>('button');
  readonly disabled = input<boolean>(false);
  readonly loading = input<boolean>(false);
  readonly fullWidth = input<boolean>(false);
  readonly ariaLabel = input<string | undefined>(undefined);

  protected readonly buttonClasses = computed(() => {
    const base =
      'inline-flex items-center justify-center border font-medium transition-colors cursor-pointer disabled:cursor-not-allowed disabled:opacity-55';
    const width = this.fullWidth() ? 'w-full' : '';
    return `${base} ${VARIANT_CLASSES[this.variant()]} ${SIZE_CLASSES[this.size()]} ${width}`.trim();
  });
}
