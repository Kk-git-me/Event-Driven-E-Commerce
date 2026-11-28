import { OrderStatus } from '../../shared/models/status-maps';

export interface StatusTransitionDto {
  fromStatus: string | null;
  toStatus: string;
  reason: string | null;
  timestamp: string;
}

export interface OrderTrackingDto {
  orderId: string;
  currentStatus: OrderStatus;
  timeline: StatusTransitionDto[];
}

export interface OrderSseEvent {
  event: 'CONNECTED' | 'ORDER_STATUS_CHANGED';
  orderId: string;
  status?: OrderStatus;
  message: string;
  timestamp: string;
}
