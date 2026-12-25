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
