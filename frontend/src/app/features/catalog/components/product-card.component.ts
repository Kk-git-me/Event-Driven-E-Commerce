import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { LucideImage, LucideShoppingCart } from '@lucide/angular';
import { PLATFORM_CONFIG, resolveProductImageUrl } from '../../../core/config/app-config';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { CurrencyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
import { ProductDto } from '../catalog.models';

@Component({
  selector: 'app-product-card',
  imports: [RouterLink, LucideImage, LucideShoppingCart, AppButtonComponent, CurrencyFormatPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <article
      class="group flex h-full flex-col overflow-hidden rounded-2xl border border-border bg-surface shadow-xs transition-shadow hover:shadow-md"
    >
      <a
        [routerLink]="['/products', product().id]"
        class="relative block aspect-4/3 overflow-hidden bg-surface-subtle"
      >
        @if (imageUrl() && !imageFailed()) {
          <img
            [src]="imageUrl()"
            [alt]="product().name"
            loading="lazy"
            (error)="imageFailed.set(true)"
            class="h-full w-full object-cover transition-transform duration-300 group-hover:scale-103"
          />
        } @else {
          <div class="flex h-full w-full flex-col items-center justify-center gap-2 text-ink-muted">
            <svg lucideImage class="h-8 w-8"></svg>
            <span class="text-xs">No image preview</span>
          </div>
        }
      </a>

      <div class="flex flex-1 flex-col p-4">
        <p class="text-xs font-medium tracking-wide text-brand-700 uppercase">
          {{ product().categoryName }}
        </p>

        <h3 class="mt-1 line-clamp-2 text-base font-semibold text-ink">
          <a
            [routerLink]="['/products', product().id]"
            class="hover:text-brand-700 hover:underline"
          >
            {{ product().name }}
          </a>
        </h3>

        @if (product().description) {
          <p class="mt-1.5 line-clamp-2 text-xs leading-relaxed text-ink-muted">
            {{ product().description }}
          </p>
        }

        <div class="mt-auto flex items-center justify-between gap-2 pt-4">
          <span class="text-lg font-bold text-ink">
            {{ product().price | currencyFormat }}
          </span>

          @if (showAddToCart()) {
            <app-button
              variant="primary"
              size="sm"
              [loading]="adding()"
              [ariaLabel]="'Add ' + product().name + ' to cart'"
              (click)="addToCart.emit(product())"
            >
              <svg lucideShoppingCart class="h-3.5 w-3.5"></svg>
              Add
            </app-button>
          }
        </div>
      </div>
    </article>
  `,
})
export class ProductCardComponent {
  private readonly config = inject(PLATFORM_CONFIG);

  readonly product = input.required<ProductDto>();
  readonly showAddToCart = input<boolean>(true);
  readonly adding = input<boolean>(false);

  readonly addToCart = output<ProductDto>();

  protected readonly imageFailed = signal(false);

  protected readonly imageUrl = computed(() => {
    const keys = this.product().imageKeys;
    if (!keys || keys.length === 0) {
      return null;
    }
    return resolveProductImageUrl(keys[0], this.config.imageBaseUrl);
  });
}
