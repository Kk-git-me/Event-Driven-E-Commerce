import { InjectionToken } from '@angular/core';
import { environment } from '../../../environments/environment';

export interface PlatformConfig {
  appName: string;
  defaultCurrency: string;
  defaultLocale: string;
  imageBaseUrl: string;
}

export const PLATFORM_CONFIG = new InjectionToken<PlatformConfig>('PLATFORM_CONFIG', {
  providedIn: 'root',
  factory: () => ({
    appName: 'Aurelia Commerce',
    defaultCurrency: environment.defaultCurrency,
    defaultLocale: environment.defaultLocale,
    imageBaseUrl: environment.imageBaseUrl,
  }),
});

export function resolveProductImageUrl(imageKey: string, imageBaseUrl: string): string | null {
  if (!imageKey) {
    return null;
  }
  if (imageKey.startsWith('https://') || imageKey.startsWith('http://')) {
    return imageKey;
  }
  const cleanBase = imageBaseUrl.replace(/\/+$/, '');
  if (!cleanBase) {
    return null;
  }
  const cleanKey = imageKey.replace(/^\/+/, '');
  return `${cleanBase}/${cleanKey}`;
}
