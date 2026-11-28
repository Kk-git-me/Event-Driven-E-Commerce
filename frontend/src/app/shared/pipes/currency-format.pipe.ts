import { Pipe, PipeTransform, inject } from '@angular/core';
import { PLATFORM_CONFIG } from '../../core/config/app-config';

@Pipe({
  name: 'currencyFormat',
})
export class CurrencyFormatPipe implements PipeTransform {
  private readonly config = inject(PLATFORM_CONFIG);

  transform(
    value: number | string | null | undefined,
    currency: string = this.config.defaultCurrency,
    locale: string = this.config.defaultLocale,
  ): string {
    if (value === null || value === undefined || value === '') {
      return '—';
    }
    const numeric = typeof value === 'string' ? Number(value) : value;
    if (!Number.isFinite(numeric)) {
      return '—';
    }

    try {
      return new Intl.NumberFormat(locale, {
        style: 'currency',
        currency,
        minimumFractionDigits: 2,
        maximumFractionDigits: 2,
      }).format(numeric);
    } catch {
      return `${currency} ${numeric.toFixed(2)}`;
    }
  }
}
