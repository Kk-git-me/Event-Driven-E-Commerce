import {
  ChangeDetectionStrategy,
  Component,
  OnInit,
  computed,
  inject,
  signal,
} from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import {
  LucideCheckCircle2,
  LucidePackageCheck,
  LucideRefreshCw,
  LucideTruck,
} from '@lucide/angular';
import { ApiError, ApiErrorException } from '../../../core/http/api-error.models';
import { CurrencyFormatPipe } from '../../../shared/pipes/currency-format.pipe';
import { DateFormatPipe } from '../../../shared/pipes/date-format.pipe';
import { StatusBadgeComponent } from '../../../shared/ui/badge/status-badge.component';
import { AppButtonComponent } from '../../../shared/ui/button/button.component';
import { EmptyStateComponent } from '../../../shared/ui/empty-state/empty-state.component';
import { ErrorStateComponent } from '../../../shared/ui/error-state/error-state.component';
import { FormFieldComponent } from '../../../shared/ui/form-field/form-field.component';
import { PageHeaderComponent } from '../../../shared/ui/page-header/page-header.component';
import { SkeletonComponent } from '../../../shared/ui/skeleton/skeleton.component';
import { ToastService } from '../../../shared/ui/toast/toast.service';
import { SellerApi } from '../data-access/seller.api';
import { SellerFulfillmentDto } from '../seller.models';

const FULFILLABLE_ORDER_STATUSES = new Set([
  'CONFIRMED',
  'PROCESSING',
  'PARTIALLY_SHIPPED',
  'SHIPPED',
]);

@Component({
  selector: 'app-seller-orders-page',
  imports: [
    ReactiveFormsModule,
    LucideRefreshCw,
    LucidePackageCheck,
    LucideCheckCircle2,
    LucideTruck,
    PageHeaderComponent,
    AppButtonComponent,
    FormFieldComponent,
    StatusBadgeComponent,
    SkeletonComponent,
    EmptyStateComponent,
    ErrorStateComponent,
    CurrencyFormatPipe,
    DateFormatPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-page-header
      title="Seller Fulfillments"
      subtitle="Accept confirmed orders, dispatch shipments, and mark deliveries complete."
      [breadcrumbs]="[{ label: 'Seller Hub', route: '/seller' }, { label: 'Orders' }]"
    >
      <app-button variant="secondary" size="sm" [loading]="loading()" (click)="loadFulfillments()">
        <svg lucideRefreshCw class="h-3.5 w-3.5"></svg>
        Refresh
      </app-button>
    </app-page-header>

    @if (loading() && fulfillments().length === 0) {
      <app-skeleton shape="row" [count]="4" />
    } @else if (error(); as err) {
      <app-error-state
        title="Unable to load seller fulfillments"
        [message]="err.message"
        [correlationId]="err.correlationId"
        (retry)="loadFulfillments()"
      />
    } @else if (fulfillments().length === 0) {
      <app-empty-state
        title="No fulfillments yet"
        description="Seller fulfillment records appear here when buyers place orders containing your products."
      />
    } @else {
      <div class="grid gap-6 lg:grid-cols-3">
        <div class="space-y-3 lg:col-span-2">
          @for (item of fulfillments(); track item.id) {
            <button
              type="button"
              (click)="inspectFulfillment(item.id)"
              class="w-full rounded-2xl border bg-surface p-5 text-left transition-colors hover:border-brand-300"
              [class]="
                selectedFulfillment()?.id === item.id
                  ? 'border-brand-600 ring-1 ring-brand-600'
                  : 'border-border'
              "
            >
              <div class="flex flex-wrap items-center justify-between gap-2">
                <span
                  class="inline-flex items-center gap-2 font-mono text-xs font-semibold text-ink"
                >
                  <svg lucidePackageCheck class="h-4 w-4 text-brand-700"></svg>
                  Fulfillment #{{ item.id.slice(0, 8) }}
                </span>
                <div class="flex flex-wrap items-center gap-2">
                  @if (item.order?.status; as ordStatus) {
                    <span class="text-[11px] text-ink-muted">Order: {{ ordStatus }}</span>
                  }
                  <app-status-badge [status]="item.status" />
                </div>
              </div>

              <div class="mt-2 flex flex-wrap gap-x-6 gap-y-1 text-xs text-ink-muted">
                <span>Created {{ item.createdAt | dateFormat: 'medium' }}</span>
                <span>Updated {{ item.updatedAt | dateFormat: 'medium' }}</span>
              </div>
            </button>
          }
        </div>

        <aside
          aria-label="Selected fulfillment details"
          class="rounded-2xl border border-border bg-surface p-6 shadow-xs"
        >
          <h2 class="text-base font-semibold text-ink">Fulfillment Details</h2>
          @if (loadingDetail()) {
            <div class="mt-4">
              <app-skeleton shape="text" [count]="4" />
            </div>
          } @else if (selectedFulfillment(); as detail) {
            <dl class="mt-4 space-y-3 text-sm">
              <div>
                <dt class="text-xs text-ink-muted">Fulfillment ID</dt>
                <dd class="font-mono text-xs text-ink">{{ detail.id }}</dd>
              </div>
              <div>
                <dt class="text-xs text-ink-muted">Fulfillment Status</dt>
                <dd class="mt-1">
                  <app-status-badge [status]="detail.status" />
                </dd>
              </div>
              @if (detail.order; as ord) {
                <div>
                  <dt class="text-xs text-ink-muted">Parent Order</dt>
                  <dd class="mt-1 flex flex-wrap items-center gap-2">
                    <span class="font-mono text-xs text-ink">#{{ ord.id.slice(0, 8) }}</span>
                    @if (ord.status) {
                      <app-status-badge [status]="ord.status" />
                    }
                  </dd>
                </div>
              }
              <div>
                <dt class="text-xs text-ink-muted">Allocated Items</dt>
                <dd class="mt-1">
                  @if (detail.items && detail.items.length > 0) {
                    <ul class="space-y-1.5 text-xs text-ink">
                      @for (line of detail.items; track line.id) {
                        <li
                          class="flex items-center justify-between gap-2 rounded-lg bg-surface-subtle px-2.5 py-1.5"
                        >
                          <span>
                            {{ line.quantity }}×
                            {{ line.orderItem?.productName ?? 'Order item ' + line.id.slice(0, 8) }}
                          </span>
                          @if (line.orderItem?.unitPrice !== undefined) {
                            <span class="font-medium text-ink-muted">
                              {{ line.orderItem!.unitPrice! * line.quantity | currencyFormat }}
                            </span>
                          }
                        </li>
                      }
                    </ul>
                  } @else {
                    <span class="text-xs text-ink-muted">No line items recorded.</span>
                  }
                </dd>
              </div>
            </dl>

            <div class="mt-5 border-t border-border pt-4">
              @if (detail.status === 'PENDING') {
                @if (canFulfillSelected()) {
                  <app-button
                    variant="primary"
                    size="sm"
                    [fullWidth]="true"
                    [loading]="mutating()"
                    (click)="acceptSelected(detail)"
                  >
                    <svg lucideCheckCircle2 class="h-4 w-4"></svg>
                    Accept Fulfillment
                  </app-button>
                  <div class="h-3"></div>
                  <app-button
                    variant="destructive"
                    size="sm"
                    [fullWidth]="true"
                    [loading]="mutating()"
                    (click)="acceptSelected(detail)"
                  >
                    <svg lucideCheckCircle2 class="h-4 w-4"></svg>
                    Reject Fulfillment
                  </app-button>
                } @else {
                  <p class="rounded-lg bg-surface-muted p-3 text-xs text-ink-muted">
                    Waiting for order payment confirmation before fulfillment can be accepted
                    (current order status: {{ detail.order?.status ?? 'PENDING' }}).
                  </p>
                }
              } @else if (detail.status === 'PROCESSING') {
                <form [formGroup]="shipForm" (ngSubmit)="shipSelected(detail)" class="space-y-3">
                  <app-form-field label="Carrier (optional)" forId="ship-carrier">
                    <input
                      id="ship-carrier"
                      type="text"
                      formControlName="carrier"
                      placeholder="e.g. UPS, FedEx, DHL"
                      class="w-full rounded-lg border border-border bg-surface px-3 py-1.5 text-xs text-ink focus:border-brand-600 focus:outline-hidden"
                    />
                  </app-form-field>
                  <app-form-field label="Tracking Number (optional)" forId="ship-tracking">
                    <input
                      id="ship-tracking"
                      type="text"
                      formControlName="trackingNumber"
                      placeholder="Auto-generated if left blank"
                      class="w-full rounded-lg border border-border bg-surface px-3 py-1.5 text-xs text-ink focus:border-brand-600 focus:outline-hidden"
                    />
                  </app-form-field>
                  <app-button
                    variant="primary"
                    size="sm"
                    type="submit"
                    [fullWidth]="true"
                    [loading]="mutating()"
                  >
                    <svg lucideTruck class="h-4 w-4"></svg>
                    Mark as Shipped
                  </app-button>
                </form>
              } @else if (detail.status === 'SHIPPED') {
                <app-button
                  variant="primary"
                  size="sm"
                  [fullWidth]="true"
                  [loading]="mutating()"
                  (click)="deliverSelected(detail)"
                >
                  <svg lucidePackageCheck class="h-4 w-4"></svg>
                  Mark as Delivered
                </app-button>
              }
            </div>
          } @else {
            <p class="mt-3 text-xs text-ink-muted">
              Select a fulfillment record from the list to inspect items and update shipping status.
            </p>
          }
        </aside>
      </div>
    }
  `,
})
export class SellerOrdersPageComponent implements OnInit {
  private readonly fb = inject(FormBuilder);
  private readonly sellerApi = inject(SellerApi);
  private readonly toast = inject(ToastService);

  protected readonly fulfillments = signal<SellerFulfillmentDto[]>([]);
  protected readonly selectedFulfillment = signal<SellerFulfillmentDto | null>(null);
  protected readonly loading = signal(true);
  protected readonly loadingDetail = signal(false);
  protected readonly mutating = signal(false);
  protected readonly error = signal<ApiError | null>(null);

  readonly shipForm = this.fb.nonNullable.group({
    carrier: [''],
    trackingNumber: [''],
  });

  protected readonly canFulfillSelected = computed(() => {
    const status = this.selectedFulfillment()?.order?.status;
    return !!status && FULFILLABLE_ORDER_STATUSES.has(status);
  });

  ngOnInit(): void {
    this.loadFulfillments();
  }

  loadFulfillments(): void {
    this.loading.set(true);
    this.error.set(null);

    this.sellerApi.getSellerFulfillments().subscribe({
      next: (list) => {
        this.fulfillments.set(list);
        this.loading.set(false);
        if (list.length > 0) {
          const currentId = this.selectedFulfillment()?.id;
          const next = list.find((f) => f.id === currentId) ?? list[0];
          this.selectedFulfillment.set(next);
        }
      },
      error: (err: unknown) => {
        this.loading.set(false);
        this.error.set(
          err instanceof ApiErrorException
            ? err.apiError
            : {
                status: 500,
                errorCode: 'LOAD_ERROR',
                message: 'Could not load seller fulfillments.',
                isNetworkError: false,
              },
        );
      },
    });
  }

  inspectFulfillment(fulfillmentId: string): void {
    this.loadingDetail.set(true);
    this.sellerApi.getFulfillmentById(fulfillmentId).subscribe({
      next: (detail) => {
        this.selectedFulfillment.set(detail);
        this.loadingDetail.set(false);
      },
      error: () => {
        this.loadingDetail.set(false);
        const fallback = this.fulfillments().find((f) => f.id === fulfillmentId) ?? null;
        this.selectedFulfillment.set(fallback);
      },
    });
  }

  acceptSelected(detail: SellerFulfillmentDto): void {
    this.mutating.set(true);
    this.sellerApi.acceptFulfillment(detail.id).subscribe({
      next: (updated) => {
        this.applyUpdate(updated);
        this.toast.success('Fulfillment accepted', 'Order is now marked as processing.');
      },
      error: (err: unknown) => this.handleMutationError(err, 'Could not accept fulfillment'),
    });
  }

  shipSelected(detail: SellerFulfillmentDto): void {
    this.mutating.set(true);
    const raw = this.shipForm.getRawValue();
    this.sellerApi
      .shipFulfillment(detail.id, {
        carrier: raw.carrier.trim() || undefined,
        trackingNumber: raw.trackingNumber.trim() || undefined,
      })
      .subscribe({
        next: (updated) => {
          this.shipForm.reset({ carrier: '', trackingNumber: '' });
          this.applyUpdate(updated);
          this.toast.success('Shipment dispatched', 'Buyer tracking timeline updated.');
        },
        error: (err: unknown) => this.handleMutationError(err, 'Could not ship fulfillment'),
      });
  }

  deliverSelected(detail: SellerFulfillmentDto): void {
    this.mutating.set(true);
    this.sellerApi.deliverFulfillment(detail.id).subscribe({
      next: (updated) => {
        this.applyUpdate(updated);
        this.toast.success('Fulfillment delivered', 'Order marked as delivered.');
      },
      error: (err: unknown) => this.handleMutationError(err, 'Could not mark delivered'),
    });
  }

  private applyUpdate(updated: SellerFulfillmentDto): void {
    this.mutating.set(false);
    this.selectedFulfillment.set(updated);
    this.fulfillments.update((list) =>
      list.map((item) => (item.id === updated.id ? updated : item)),
    );
  }

  private handleMutationError(err: unknown, title: string): void {
    this.mutating.set(false);
    const msg =
      err instanceof ApiErrorException
        ? err.apiError.message
        : 'Unable to update fulfillment state.';
    this.toast.error(title, msg);
  }
}
