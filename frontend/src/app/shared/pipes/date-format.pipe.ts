import { Pipe, PipeTransform, inject } from '@angular/core';
import { PLATFORM_CONFIG } from '../../core/config/app-config';

@Pipe({
  name: 'dateFormat',
})
export class DateFormatPipe implements PipeTransform {
  private readonly config = inject(PLATFORM_CONFIG);

  transform(
    value: string | Date | number | null | undefined,
    mode: 'short' | 'medium' | 'dateOnly' = 'medium',
    locale: string = this.config.defaultLocale,
  ): string {
    if (value === null || value === undefined || value === '') {
      return '—';
    }

    const date = value instanceof Date ? value : new Date(value);
    if (Number.isNaN(date.getTime())) {
      return '—';
    }

    const options: Intl.DateTimeFormatOptions =
      mode === 'dateOnly'
        ? { dateStyle: 'medium' }
        : mode === 'short'
          ? { dateStyle: 'short', timeStyle: 'short' }
          : { dateStyle: 'medium', timeStyle: 'short' };

    return new Intl.DateTimeFormat(locale, options).format(date);
  }
}
