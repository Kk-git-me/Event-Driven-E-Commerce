export type StatusTone = 'neutral' | 'info' | 'warning' | 'success' | 'danger';

export interface StatusDisplay {
  label: string;
  tone: StatusTone;
  badgeClasses: string;
  dotClasses: string;
}

const TONE_CLASSES: Record<StatusTone, { badgeClasses: string; dotClasses: string }> = {
  neutral: {
    badgeClasses: 'border-border bg-surface-subtle text-ink-muted',
    dotClasses: 'bg-ink-subtle',
  },
  info: {
    badgeClasses: 'border-info-200 bg-info-50 text-info-700',
    dotClasses: 'bg-info-600',
  },
  warning: {
    badgeClasses: 'border-warning-200 bg-warning-50 text-warning-700',
    dotClasses: 'bg-warning-600',
  },
  success: {
    badgeClasses: 'border-success-200 bg-success-50 text-success-700',
    dotClasses: 'bg-success-600',
  },
  danger: {
    badgeClasses: 'border-danger-200 bg-danger-50 text-danger-700',
    dotClasses: 'bg-danger-600',
  },
};

function entry(label: string, tone: StatusTone): StatusDisplay {
  return {
    label,
    tone,
    badgeClasses: TONE_CLASSES[tone].badgeClasses,
    dotClasses: TONE_CLASSES[tone].dotClasses,
  };
}

export type OrderStatus =
  | 'PENDING'
  | 'INVENTORY_RESERVED'
  | 'PAYMENT_PENDING'
  | 'CONFIRMED'
  | 'PROCESSING'
  | 'PARTIALLY_SHIPPED'
  | 'SHIPPED'
  | 'DELIVERED'
  | 'CANCELLATION_PENDING'
  | 'CANCELLED'
  | 'REFUND_PENDING'
  | 'REFUNDED'
  | 'FAILED'
  | 'REJECTED';

export type FulfillmentStatus = 'PENDING' | 'PROCESSING' | 'SHIPPED' | 'DELIVERED' | 'CANCELLED';

export type ProductStatus = 'ACTIVE' | 'DRAFT' | 'ARCHIVED';

export type PaymentStatus = 'PENDING' | 'SUCCESS' | 'FAILED' | 'UNKNOWN' | 'REFUNDED';

export const STATUS_DISPLAY_MAP: Record<string, StatusDisplay> = {
  // Order & Fulfillment & Payment shared states
  PENDING: entry('Pending', 'warning'),
  INVENTORY_RESERVED: entry('Stock Reserved', 'info'),
  PAYMENT_PENDING: entry('Awaiting Payment', 'warning'),
  CONFIRMED: entry('Confirmed', 'success'),
  PROCESSING: entry('Processing', 'info'),
  PARTIALLY_SHIPPED: entry('Partially Shipped', 'info'),
  SHIPPED: entry('Shipped', 'info'),
  DELIVERED: entry('Delivered', 'success'),
  CANCELLATION_PENDING: entry('Cancelling', 'warning'),
  CANCELLED: entry('Cancelled', 'neutral'),
  REFUND_PENDING: entry('Refund Pending', 'warning'),
  REFUNDED: entry('Refunded', 'neutral'),
  FAILED: entry('Failed', 'danger'),
  REJECTED: entry('Rejected', 'danger'),

  // Product statuses
  ACTIVE: entry('Active', 'success'),
  DRAFT: entry('Draft', 'warning'),
  ARCHIVED: entry('Archived', 'neutral'),

  // Payment statuses
  SUCCESS: entry('Paid', 'success'),
  UNKNOWN: entry('Reconciling', 'warning'),

  // Stock availability
  IN_STOCK: entry('In Stock', 'success'),
  LOW_STOCK: entry('Low Stock', 'warning'),
  OUT_OF_STOCK: entry('Out of Stock', 'danger'),
};

export function getStatusDisplay(status: string | null | undefined): StatusDisplay {
  if (!status) {
    return entry('Unknown', 'neutral');
  }
  const normalized = status.trim().toUpperCase();
  return STATUS_DISPLAY_MAP[normalized] ?? entry(status, 'neutral');
}
