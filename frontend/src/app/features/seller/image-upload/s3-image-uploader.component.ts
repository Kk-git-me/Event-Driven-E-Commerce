import { HttpEventType } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { LucideImage, LucideRefreshCw, LucideUpload, LucideX } from '@lucide/angular';
import { Subscription, filter, switchMap, tap } from 'rxjs';
import { PLATFORM_CONFIG, resolveProductImageUrl } from '../../../core/config/app-config';
import { ApiErrorException } from '../../../core/http/api-error.models';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { ToastService } from '../../../shared/ui/toast/toast.service';
import { SellerApi } from '../data-access/seller.api';

const ALLOWED_IMAGE_TYPES: ReadonlySet<string> = new Set(['image/jpeg', 'image/png', 'image/webp']);
const MAX_IMAGE_BYTES = 10 * 1024 * 1024; // 10MB matching S3ImageService

type UploadStage =
  'idle' | 'requesting-url' | 'uploading-s3' | 'confirming' | 'completed' | 'error';

@Component({
  selector: 'app-s3-image-uploader',
  imports: [LucideUpload, LucideImage, LucideX, LucideRefreshCw, AppButtonComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="space-y-4">
      <div>
        <label
          [for]="inputId"
          class="flex cursor-pointer flex-col items-center justify-center rounded-xl border border-dashed border-border-strong bg-surface-muted px-4 py-6 text-center transition-colors hover:border-brand-400 hover:bg-surface-subtle"
        >
          <svg lucideUpload class="h-6 w-6 text-brand-700"></svg>
          <span class="mt-2 text-sm font-medium text-ink">
            Select a product image to upload to Amazon S3
          </span>
          <span class="mt-1 text-xs text-ink-muted"> JPEG, PNG, or WebP up to 10 MB </span>
          <input
            [id]="inputId"
            type="file"
            accept="image/jpeg,image/png,image/webp"
            (change)="onFileSelected($event)"
            class="sr-only"
          />
        </label>
      </div>

      @if (validationError(); as vErr) {
        <p
          role="alert"
          class="rounded-lg border border-danger-200 bg-danger-50 px-3 py-2 text-xs font-medium text-danger-700"
        >
          {{ vErr }}
        </p>
      }

      @if (selectedFile(); as file) {
        <div class="rounded-xl border border-border bg-surface p-4">
          <div class="flex flex-col gap-4 sm:flex-row sm:items-center">
            @if (previewUrl(); as preview) {
              <img
                [src]="preview"
                [alt]="'Preview of ' + file.name"
                class="h-20 w-20 shrink-0 rounded-lg border border-border object-cover"
              />
            }
            <div class="min-w-0 flex-1 space-y-2">
              <div class="flex items-center justify-between gap-2">
                <p class="truncate text-sm font-medium text-ink">{{ file.name }}</p>
                <span class="shrink-0 text-xs text-ink-muted">
                  {{ formatFileSize(file.size) }}
                </span>
              </div>

              @if (stage() !== 'idle') {
                <div class="space-y-1">
                  <div class="flex items-center justify-between text-xs text-ink-muted">
                    <span>{{ stageLabel() }}</span>
                    <span>{{ progress() }}%</span>
                  </div>
                  <div
                    role="progressbar"
                    [attr.aria-valuenow]="progress()"
                    aria-valuemin="0"
                    aria-valuemax="100"
                    class="h-2 w-full overflow-hidden rounded-full bg-surface-subtle"
                  >
                    <div
                      class="h-full rounded-full transition-all duration-150"
                      [class]="stage() === 'error' ? 'bg-danger-600' : 'bg-brand-600'"
                      [style.width.%]="progress()"
                    ></div>
                  </div>
                </div>
              }

              @if (uploadError(); as uErr) {
                <p role="alert" class="text-xs font-medium text-danger-600">{{ uErr }}</p>
              }

              <div class="flex flex-wrap gap-2">
                @if (stage() === 'idle') {
                  <app-button variant="primary" size="sm" (click)="startUpload()">
                    <svg lucideUpload class="h-3.5 w-3.5"></svg>
                    Upload to S3
                  </app-button>
                }
                @if (isUploading()) {
                  <app-button variant="secondary" size="sm" (click)="cancelUpload()">
                    <svg lucideX class="h-3.5 w-3.5"></svg>
                    Cancel
                  </app-button>
                }
                @if (stage() === 'error') {
                  <app-button variant="primary" size="sm" (click)="startUpload()">
                    <svg lucideRefreshCw class="h-3.5 w-3.5"></svg>
                    Retry Upload
                  </app-button>
                }
              </div>
            </div>
          </div>
        </div>
      }

      @if (attachedKeys().length > 0) {
        <div>
          <h3 class="mb-2 text-xs font-semibold uppercase tracking-wide text-ink-muted">
            Attached Product Images ({{ attachedKeys().length }})
          </h3>
          <div class="grid grid-cols-2 gap-3 sm:grid-cols-3">
            @for (key of attachedKeys(); track key) {
              <div class="overflow-hidden rounded-xl border border-border bg-surface-muted p-2">
                @if (resolveImage(key); as imgUrl) {
                  <img
                    [src]="imgUrl"
                    [alt]="'Product asset ' + key"
                    class="h-24 w-full rounded-lg object-cover"
                  />
                } @else {
                  <div
                    class="flex h-24 w-full flex-col items-center justify-center rounded-lg bg-surface-subtle p-2 text-center text-ink-subtle"
                  >
                    <svg lucideImage class="h-5 w-5"></svg>
                    <span class="mt-1 line-clamp-2 break-all font-mono text-[10px]">
                      {{ key }}
                    </span>
                  </div>
                }
              </div>
            }
          </div>
        </div>
      }
    </div>
  `,
})
export class S3ImageUploaderComponent {
  readonly productId = input.required<string>();
  readonly existingImageKeys = input<string[]>([]);
  readonly uploadedKey = output<string>();

  private readonly sellerApi = inject(SellerApi);
  private readonly toast = inject(ToastService);
  private readonly config = inject(PLATFORM_CONFIG);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly inputId = `s3-image-input-${Math.random().toString(36).slice(2, 8)}`;
  protected readonly selectedFile = signal<File | null>(null);
  protected readonly previewUrl = signal<string | null>(null);
  protected readonly validationError = signal<string | null>(null);
  protected readonly uploadError = signal<string | null>(null);
  protected readonly stage = signal<UploadStage>('idle');
  protected readonly progress = signal(0);
  private readonly sessionKeys = signal<string[]>([]);

  private activeSub: Subscription | null = null;

  protected readonly attachedKeys = computed(() => {
    const combined = new Set([...this.existingImageKeys(), ...this.sessionKeys()]);
    return Array.from(combined);
  });

  protected readonly isUploading = computed(
    () =>
      this.stage() === 'requesting-url' ||
      this.stage() === 'uploading-s3' ||
      this.stage() === 'confirming',
  );

  protected readonly stageLabel = computed(() => {
    switch (this.stage()) {
      case 'requesting-url':
        return 'Requesting Amazon S3 pre-signed URL...';
      case 'uploading-s3':
        return 'Uploading directly to Amazon S3...';
      case 'confirming':
        return 'Confirming object key with catalog service...';
      case 'completed':
        return 'Upload confirmed';
      case 'error':
        return 'Upload failed';
      default:
        return 'Ready';
    }
  });

  constructor() {
    this.destroyRef.onDestroy(() => {
      this.activeSub?.unsubscribe();
      this.revokePreview();
    });
  }

  onFileSelected(event: Event): void {
    const inputEl = event.target as HTMLInputElement;
    const file = inputEl.files?.[0] ?? null;
    this.validationError.set(null);
    this.uploadError.set(null);
    this.progress.set(0);
    this.stage.set('idle');

    if (!file) {
      return;
    }

    if (!ALLOWED_IMAGE_TYPES.has(file.type)) {
      this.validationError.set('Unsupported format. Select a JPEG, PNG, or WebP image.');
      inputEl.value = '';
      return;
    }

    if (file.size <= 0 || file.size > MAX_IMAGE_BYTES) {
      this.validationError.set('Image must be smaller than 10 MB.');
      inputEl.value = '';
      return;
    }

    this.revokePreview();
    this.selectedFile.set(file);
    this.previewUrl.set(globalThis.URL.createObjectURL(file));
  }

  startUpload(): void {
    const file = this.selectedFile();
    if (!file || this.isUploading()) {
      return;
    }

    this.activeSub?.unsubscribe();
    this.uploadError.set(null);
    this.progress.set(5);
    this.stage.set('requesting-url');

    let capturedKey = '';

    this.activeSub = this.sellerApi
      .requestUploadUrl(this.productId(), file.type)
      .pipe(
        switchMap((details) => {
          capturedKey = details.s3Key;
          this.stage.set('uploading-s3');
          return this.sellerApi.uploadFileToS3(details.uploadUrl, file).pipe(
            tap((httpEvent) => {
              if (httpEvent.type === HttpEventType.UploadProgress) {
                const total = httpEvent.total ?? file.size;
                const pct = total > 0 ? Math.round((httpEvent.loaded / total) * 85) + 10 : 50;
                this.progress.set(Math.min(95, pct));
              }
            }),
          );
        }),
        filter((httpEvent) => httpEvent.type === HttpEventType.Response),
        switchMap(() => {
          this.stage.set('confirming');
          this.progress.set(96);
          return this.sellerApi.confirmUpload(this.productId(), capturedKey);
        }),
      )
      .subscribe({
        next: () => {
          this.progress.set(100);
          this.stage.set('completed');
          this.sessionKeys.update((keys) => [...keys, capturedKey]);
          this.uploadedKey.emit(capturedKey);
          this.toast.success('Image uploaded', `${file.name} attached to product.`);
          this.revokePreview();
          this.selectedFile.set(null);
        },
        error: (err: unknown) => {
          this.stage.set('error');
          const msg =
            err instanceof ApiErrorException
              ? err.apiError.message
              : 'Amazon S3 upload failed. Verify your S3 bucket CORS configuration or retry.';
          this.uploadError.set(msg);
          this.toast.error('Upload failed', msg);
        },
      });
  }

  cancelUpload(): void {
    this.activeSub?.unsubscribe();
    this.activeSub = null;
    this.stage.set('idle');
    this.progress.set(0);
    this.toast.info('Upload cancelled');
  }

  protected resolveImage(key: string): string | null {
    return resolveProductImageUrl(key, this.config.imageBaseUrl);
  }

  protected formatFileSize(bytes: number): string {
    if (bytes < 1024) {
      return `${bytes} B`;
    }
    if (bytes < 1024 * 1024) {
      return `${(bytes / 1024).toFixed(1)} KB`;
    }
    return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
  }

  private revokePreview(): void {
    const existing = this.previewUrl();
    if (existing) {
      globalThis.URL.revokeObjectURL(existing);
      this.previewUrl.set(null);
    }
  }
}
