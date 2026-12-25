import type { DaySlots, OrderDetail, SlotView } from '@supermarket/shared';
import type { FoodType } from './queries.ts';

const whole = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 });
const exact = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR' });

/** ₹1,299 or ₹49.50. Paise appear only when there are any. */
export function rupees(amount: number): string {
  return Number.isInteger(amount) ? whole.format(amount) : exact.format(amount);
}

const day = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'long', year: 'numeric' });

/** Takes a plain date such as 2026-12-30, which belongs to no time zone. */
export function longDate(isoDate: string): string {
  const [year, month, date] = isoDate.split('-').map(Number);
  return day.format(new Date(year!, month! - 1, date));
}

/** +919876543210 becomes +91 98765 43210. */
export function phoneNumber(e164: string): string {
  return e164.replace(/^\+91(\d{5})(\d{5})$/, '+91 $1 $2');
}

const PER: Record<string, [divide: number, label: string]> = {
  KG: [1, 'kg'],
  GRAM: [1000, 'kg'],
  LITRE: [1, 'litre'],
  ML: [1000, 'litre'],
};

/** Price per kilo or litre, so that sizes can be compared. Null when the unit cannot be compared, or it is the price itself. */
export function unitPrice(price: number, unit: string, quantity: number): string | null {
  const per = PER[unit];
  if (!per || quantity === per[0]) return null;
  return `${rupees(Math.round((price * per[0]) / quantity))} per ${per[1]}`;
}

export const foodLabel: Record<FoodType, string> = {
  VEGAN: 'Vegan',
  VEG: 'Vegetarian',
  EGG: 'Contains egg',
  NON_VEG: 'Non-vegetarian',
};

const shortDay = new Intl.DateTimeFormat('en-IN', { weekday: 'short', day: 'numeric', month: 'short' });
const moment = new Intl.DateTimeFormat('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' });
const clock = new Intl.DateTimeFormat('en-IN', { hour: 'numeric', minute: '2-digit' });

/** A plain date as Today, Tomorrow or Sat, 27 Dec. */
export function dayName(isoDate: DaySlots['date'], now = new Date()): string {
  const [year, month, date] = isoDate.split('-').map(Number);
  const that = new Date(year!, month! - 1, date);
  const days = Math.round((that.getTime() - new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime()) / 86_400_000);
  return days === 0 ? 'Today' : days === 1 ? 'Tomorrow' : shortDay.format(that);
}

/** 09:00:00 and 11:30:00 become 9 am to 11:30 am. */
export function timeRange({ startsAt, endsAt }: Pick<SlotView, 'startsAt' | 'endsAt'>): string {
  const plain = (time: string) => {
    const [hours, minutes] = time.split(':').map(Number);
    return `${hours! % 12 || 12}${minutes ? `:${String(minutes).padStart(2, '0')}` : ''} ${hours! < 12 ? 'am' : 'pm'}`;
  };
  return `${plain(startsAt)} to ${plain(endsAt)}`;
}

export const dateTime = (instant: string) => moment.format(new Date(instant));
export const timeOfDay = (instant: string) => clock.format(new Date(instant));

export type OrderStatus = OrderDetail['status'];

export const orderStatus: Record<OrderStatus, string> = {
  ORDER_PLACED: 'Order placed',
  ORDER_CONFIRMED: 'Confirmed by the store',
  PICKING_IN_PROGRESS: 'Being picked',
  PACKED: 'Packed',
  READY_FOR_DISPATCH: 'Ready to leave the store',
  DELIVERY_ASSIGNED: 'Delivery partner assigned',
  PICKED_UP: 'With the delivery partner',
  OUT_FOR_DELIVERY: 'Out for delivery',
  ARRIVING_SOON: 'Arriving soon',
  DELIVERED: 'Delivered',
  DELIVERY_FAILED: 'Could not be delivered',
  RETURNED: 'Returned to the store',
  CANCELLED: 'Cancelled',
};

export const paymentMethod: Record<OrderDetail['paymentMethod'], string> = {
  COD: 'Cash on delivery', CASH: 'Cash', UPI: 'UPI', CARD: 'Card',
};
