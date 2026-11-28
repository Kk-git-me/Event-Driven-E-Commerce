import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { LucideArrowLeft, LucideBoxes, LucideFolderPlus, LucideSave } from '@lucide/angular';
import { forkJoin } from 'rxjs';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { StatusBadgeComponent } from '../../../shared/ui/badge/status-badge.component';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { ErrorStateComponent } from '../../../shared/ui/error-state/error-state.component';
import { FormFieldComponent } from '../../../shared/ui/form-field/form-field.component';
import { PageHeaderComponent } from '../../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../../shared/ui/skeleton/skeleton.component';
import { ToastService } from '../../../shared/ui/toast/toast.service';
import { CategoryDto, InventoryDto, ProductDto } from '../../catalog/catalog.models';
import { CatalogApi } from '../../catalog/data-access/catalog.api';
import { SellerApi } from '../data-access/seller.api';
import { S3ImageUploaderComponent } from '../image-upload/s3-image-uploader.component';
import { HasUnsavedChanges } from './unsaved-changes.guard';

@Component({
  selector: 'app-seller-product-editor-page',
  imports: [
    RouterLink,
    ReactiveFormsModule,
    LucideArrowLeft,
    LucideSave,
    LucideBoxes,
    LucideFolderPlus,
    PageHeaderComponent,
    AppButtonComponent,
    FormFieldComponent,
    StatusBadgeComponent,
    SkeletonComponent,
    ErrorStateComponent,
    S3ImageUploaderComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header
      [title]="isEditMode() ? 'Edit Product' : 'Create Product'"
      [subtitle]="
        isEditMode()
          ? 'Update product metadata, adjust inventory stock, and upload Amazon S3 images.'
          : 'Publish a new catalog item. Stock and S3 images unlock right after saving.'
      "
      [breadcrumbs]="[
        { label: 'Seller Hub', route: '/seller' },
        { label: 'Products', route: '/seller/products' },
        { label: isEditMode() ? 'Edit Product' : 'New Product' },
      ]"
    >
      <a routerLink="/seller/products">
        <app-button variant="secondary" size="sm">
          <svg lucideArrowLeft class="h-3.5 w-3.5"></svg>
          Back to Products
        </app-button>
      </a>
    </app-page-header>

    @if (loading()) {
      <app-skeleton shape="row" [count]="4" />
    } @else if (loadError(); as err) {
      <app-error-state
        title="Unable to load product editor"
        [message]="err.message"
        [correlationId]="err.correlationId"
        (retry)="initialize()"
      />
    } @else {
      <div class="grid gap-6 lg:grid-cols-3">
        <section
          aria-label="Product details form"
          class="rounded-2xl border border-border bg-surface p-6 shadow-xs lg:col-span-2"
        >
          <div class="mb-5 flex items-center justify-between">
            <h2 class="text-base font-semibold text-ink">Product Information</h2>
            @if (product(); as prod) {
              <app-status-badge [status]="prod.status" />
            }
          </div>

          <form [formGroup]="form" (ngSubmit)="saveProduct()" novalidate class="space-y-5">
            <div>
              <div class="mb-1.5 flex items-center justify-between">
                <label for="prod-category" class="block text-sm font-medium text-ink">
                  Category <span class="text-danger-600" aria-hidden="true">*</span>
                </label>
                <button
                  type="button"
                  (click)="showCategoryCreator.set(!showCategoryCreator())"
                  class="inline-flex items-center gap-1 text-xs font-medium text-brand-700 hover:underline"
                >
                  <svg lucideFolderPlus class="h-3.5 w-3.5"></svg>
                  {{ showCategoryCreator() ? 'Hide new category' : 'New category' }}
                </button>
              </div>
              <select
                id="prod-category"
                formControlName="categoryId"
                class="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-ink focus:border-brand-600 focus:outline-hidden"
              >
                <option value="">Select a category...</option>
                @for (cat of categories(); track cat.id) {
                  <option [value]="cat.id">{{ cat.name }}</option>
                }
              </select>
              @if (categoryError()) {
                <p role="alert" class="mt-1 text-xs font-medium text-danger-600">
                  {{ categoryError() }}
                </p>
              }
            </div>

            @if (showCategoryCreator()) {
              <div
                [formGroup]="categoryForm"
                class="space-y-3 rounded-xl border border-border bg-surface-muted p-4"
              >
                <p class="text-xs font-semibold uppercase tracking-wide text-ink-muted">
                  Create New Category
                </p>
                <div class="grid gap-3 sm:grid-cols-2">
                  <app-form-field
                    label="Category Name"
                    forId="new-cat-name"
                    [required]="true"
                    [error]="newCategoryNameError()"
                  >
                    <input
                      id="new-cat-name"
                      type="text"
                      formControlName="name"
                      placeholder="e.g. Mechanical Keyboards"
                      class="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-ink focus:border-brand-600 focus:outline-hidden"
                    />
                  </app-form-field>

                  <app-form-field label="Description" forId="new-cat-desc">
                    <input
                      id="new-cat-desc"
                      type="text"
                      formControlName="description"
                      placeholder="Optional category summary"
                      class="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-ink focus:border-brand-600 focus:outline-hidden"
                    />
                  </app-form-field>
                </div>
                <app-button
                  variant="secondary"
                  size="sm"
                  [loading]="creatingCategory()"
                  (click)="createCategory()"
                >
                  Save Category
                </app-button>
              </div>
            }

            <app-form-field
              label="Product Name"
              forId="prod-name"
              [required]="true"
              [error]="nameError()"
            >
              <input
                id="prod-name"
                type="text"
                formControlName="name"
                placeholder="e.g. Keychron Q1 Pro Wireless Keyboard"
                class="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-ink focus:border-brand-600 focus:outline-hidden"
              />
            </app-form-field>

            <app-form-field
              label="Description"
              forId="prod-desc"
              hint="Describe key specifications, materials, and package contents."
            >
              <textarea
                id="prod-desc"
                rows="4"
                formControlName="description"
                class="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-ink focus:border-brand-600 focus:outline-hidden"
              ></textarea>
            </app-form-field>

            <app-form-field
              label="Unit Price (USD)"
              forId="prod-price"
              [required]="true"
              [error]="priceError()"
            >
              <input
                id="prod-price"
                type="number"
                step="0.01"
                min="0"
                formControlName="price"
                class="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-ink focus:border-brand-600 focus:outline-hidden sm:max-w-xs"
              />
            </app-form-field>

            @if (submitError(); as sErr) {
              <p role="alert" class="text-sm font-medium text-danger-600">{{ sErr }}</p>
            }

            <div class="flex flex-wrap items-center gap-3 border-t border-border pt-4">
              <app-button variant="primary" size="md" type="submit" [loading]="saving()">
                <svg lucideSave class="h-4 w-4"></svg>
                {{ isEditMode() ? 'Save Changes' : 'Create Product & Continue' }}
              </app-button>
              <a routerLink="/seller/products">
                <app-button variant="secondary" size="md">Cancel</app-button>
              </a>
            </div>
          </form>
        </section>

        <div class="space-y-6">
          @if (isEditMode() && productId(); as pid) {
            <section
              aria-label="Inventory stock management"
              class="rounded-2xl border border-border bg-surface p-6 shadow-xs"
            >
              <h2 class="flex items-center gap-2 text-base font-semibold text-ink">
                <svg lucideBoxes class="h-4 w-4 text-brand-700"></svg>
                Inventory Stock
              </h2>

              @if (inventory(); as inv) {
                <div
                  class="mt-3 grid grid-cols-2 gap-3 rounded-xl bg-surface-muted p-3 text-center"
                >
                  <div>
                    <p class="text-[11px] uppercase text-ink-muted">Available</p>
                    <p class="text-lg font-bold text-ink">{{ inv.availableQuantity }}</p>
                  </div>
                  <div>
                    <p class="text-[11px] uppercase text-ink-muted">Reserved</p>
                    <p class="text-lg font-bold text-ink">{{ inv.reservedQuantity }}</p>
                  </div>
                </div>
              } @else {
                <p class="mt-2 text-xs text-ink-muted">
                  No inventory record exists yet for this product. Add stock below so buyers can
                  order it.
                </p>
              }

              <form [formGroup]="stockForm" (ngSubmit)="adjustStock()" class="mt-4 space-y-3">
                <app-form-field
                  label="Stock Adjustment Quantity"
                  forId="stock-qty"
                  [required]="true"
                  hint="Adds (or initializes) available stock units in inventory-service."
                  [error]="stockQuantityError()"
                >
                  <input
                    id="stock-qty"
                    type="number"
                    min="0"
                    step="1"
                    formControlName="quantity"
                    class="w-full rounded-lg border border-border bg-surface px-3 py-2 text-sm text-ink focus:border-brand-600 focus:outline-hidden"
                  />
                </app-form-field>

                <app-button
                  variant="secondary"
                  size="sm"
                  type="submit"
                  [fullWidth]="true"
                  [loading]="savingStock()"
                >
                  Update Stock
                </app-button>
              </form>
            </section>

            <section
              aria-label="Amazon S3 image management"
              class="rounded-2xl border border-border bg-surface p-6 shadow-xs"
            >
              <h2 class="mb-3 text-base font-semibold text-ink">Product Images (Amazon S3)</h2>
              <app-s3-image-uploader
                [productId]="pid"
                [existingImageKeys]="product()?.imageKeys ?? []"
                (uploadedKey)="onImageUploaded($event)"
              />
            </section>
          } @else {
            <aside class="rounded-2xl border border-dashed border-border-strong bg-surface p-6">
              <h2 class="text-sm font-semibold text-ink">Next Steps After Creating</h2>
              <p class="mt-2 text-xs leading-relaxed text-ink-muted">
                Once you save this product, you will be taken directly to the product editor where
                you can initialize inventory stock and upload high-resolution images directly to
                Amazon S3 using pre-signed URLs.
              </p>
            </aside>
          }
        </div>
      </div>
    }
  `,
})
export class SellerProductEditorPageComponent implements OnInit, HasUnsavedChanges {
  private readonly fb = inject(FormBuilder);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly catalogApi = inject(CatalogApi);
  private readonly sellerApi = inject(SellerApi);
  private readonly toast = inject(ToastService);

  protected readonly productId = signal<string | null>(null);
  protected readonly isEditMode = computed(() => this.productId() !== null);
  protected readonly categories = signal<CategoryDto[]>([]);
  protected readonly product = signal<ProductDto | null>(null);
  protected readonly inventory = signal<InventoryDto | null>(null);

  protected readonly loading = signal(true);
  protected readonly loadError = signal<ApiError | null>(null);
  protected readonly saving = signal(false);
  protected readonly submitError = signal<string | null>(null);
  protected readonly savingStock = signal(false);
  protected readonly showCategoryCreator = signal(false);
  protected readonly creatingCategory = signal(false);

  readonly form = this.fb.nonNullable.group({
    categoryId: ['', [Validators.required]],
    name: ['', [Validators.required, Validators.maxLength(200)]],
    description: [''],
    price: [0, [Validators.required, Validators.min(0)]],
  });

  readonly stockForm = this.fb.nonNullable.group({
    quantity: [10, [Validators.required, Validators.min(0)]],
  });

  readonly categoryForm = this.fb.nonNullable.group({
    name: ['', [Validators.required, Validators.maxLength(100)]],
    description: [''],
  });

  ngOnInit(): void {
    const paramId = this.route.snapshot.paramMap.get('productId');
    this.productId.set(paramId);
    this.initialize();
  }

  hasUnsavedChanges(): boolean {
    return this.form.dirty && !this.saving();
  }

  initialize(): void {
    this.loading.set(true);
    this.loadError.set(null);

    const pid = this.productId();
    if (!pid) {
      this.catalogApi.getCategories().subscribe({
        next: (cats) => {
          this.categories.set(cats);
          this.loading.set(false);
        },
        error: (err: unknown) => this.handleLoadError(err),
      });
      return;
    }

    forkJoin({
      categories: this.catalogApi.getCategories(),
      product: this.catalogApi.getProductById(pid),
      inventory: this.sellerApi.getInventory(pid),
    }).subscribe({
      next: ({ categories, product, inventory }) => {
        this.categories.set(categories);
        this.product.set(product);
        this.inventory.set(inventory);
        this.form.reset({
          categoryId: product.categoryId,
          name: product.name,
          description: product.description ?? '',
          price: product.price,
        });
        this.loading.set(false);
      },
      error: (err: unknown) => this.handleLoadError(err),
    });
  }

  saveProduct(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.saving.set(true);
    this.submitError.set(null);

    const raw = this.form.getRawValue();
    const payload = {
      categoryId: raw.categoryId,
      name: raw.name.trim(),
      description: raw.description.trim() || undefined,
      price: Number(raw.price),
    };

    const pid = this.productId();
    const req$ = pid
      ? this.sellerApi.updateProduct(pid, payload)
      : this.sellerApi.createProduct(payload);

    req$.subscribe({
      next: (saved) => {
        this.product.set(saved);
        this.form.markAsPristine();
        this.saving.set(false);
        if (pid) {
          this.toast.success('Product updated', `${saved.name} changes saved.`);
        } else {
          this.toast.success(
            'Product created',
            'Add inventory stock and upload Amazon S3 images below.',
          );
          void this.router.navigate(['/seller/products', saved.id, 'edit']);
        }
      },
      error: (err: unknown) => {
        this.saving.set(false);
        const msg =
          err instanceof ApiErrorException ? err.apiError.message : 'Unable to save product.';
        this.submitError.set(msg);
      },
    });
  }

  adjustStock(): void {
    const pid = this.productId();
    if (!pid || this.stockForm.invalid) {
      this.stockForm.markAllAsTouched();
      return;
    }

    this.savingStock.set(true);
    const quantity = Number(this.stockForm.controls.quantity.value);

    this.sellerApi.adjustStock({ productId: pid, quantity }).subscribe({
      next: (inv) => {
        this.inventory.set(inv);
        this.savingStock.set(false);
        this.toast.success('Inventory updated', `Available stock is now ${inv.availableQuantity}.`);
      },
      error: (err: unknown) => {
        this.savingStock.set(false);
        const msg =
          err instanceof ApiErrorException ? err.apiError.message : 'Could not update inventory.';
        this.toast.error('Stock update failed', msg);
      },
    });
  }

  createCategory(): void {
    if (this.categoryForm.invalid) {
      this.categoryForm.markAllAsTouched();
      return;
    }

    this.creatingCategory.set(true);
    const raw = this.categoryForm.getRawValue();
    this.sellerApi
      .createCategory({
        name: raw.name.trim(),
        description: raw.description.trim() || undefined,
      })
      .subscribe({
        next: (created) => {
          this.categories.update((cats) => [...cats, created]);
          this.form.controls.categoryId.setValue(created.id);
          this.form.controls.categoryId.markAsDirty();
          this.categoryForm.reset({ name: '', description: '' });
          this.showCategoryCreator.set(false);
          this.creatingCategory.set(false);
          this.toast.success('Category created', `${created.name} is ready.`);
        },
        error: (err: unknown) => {
          this.creatingCategory.set(false);
          const msg =
            err instanceof ApiErrorException ? err.apiError.message : 'Unable to create category.';
          this.toast.error('Category failed', msg);
        },
      });
  }

  onImageUploaded(s3Key: string): void {
    this.product.update((prod) =>
      prod ? { ...prod, imageKeys: [...prod.imageKeys, s3Key] } : prod,
    );
  }

  protected categoryError(): string | undefined {
    const ctrl = this.form.controls.categoryId;
    if (ctrl.touched && ctrl.hasError('required')) {
      return 'Please select a category.';
    }
    return undefined;
  }

  protected nameError(): string | undefined {
    const ctrl = this.form.controls.name;
    if (!ctrl.touched) {
      return undefined;
    }
    if (ctrl.hasError('required')) {
      return 'Product name is required.';
    }
    if (ctrl.hasError('maxlength')) {
      return 'Product name cannot exceed 200 characters.';
    }
    return undefined;
  }

  protected priceError(): string | undefined {
    const ctrl = this.form.controls.price;
    if (!ctrl.touched) {
      return undefined;
    }
    if (ctrl.hasError('required') || ctrl.hasError('min')) {
      return 'Enter a valid non-negative price.';
    }
    return undefined;
  }

  protected stockQuantityError(): string | undefined {
    const ctrl = this.stockForm.controls.quantity;
    if (ctrl.touched && (ctrl.hasError('required') || ctrl.hasError('min'))) {
      return 'Enter a non-negative integer quantity.';
    }
    return undefined;
  }

  protected newCategoryNameError(): string | undefined {
    const ctrl = this.categoryForm.controls.name;
    if (ctrl.touched && ctrl.hasError('required')) {
      return 'Category name is required.';
    }
    return undefined;
  }

  private handleLoadError(err: unknown): void {
    this.loading.set(false);
    this.loadError.set(
      err instanceof ApiErrorException
        ? err.apiError
        : {
            status: 500,
            errorCode: 'LOAD_ERROR',
            message: 'Unable to load product editor details.',
            isNetworkError: false,
          },
    );
  }
}
