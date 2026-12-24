import { describe, expect, it } from 'vitest';
import { countFilters, filtersFrom } from './filters.ts';
import { longDate, phoneNumber, rupees, unitPrice } from './format.ts';

describe('formatting', () => {
  it('writes money the Indian way, with paise only when there are any', () => {
    expect(rupees(129900)).toBe('₹1,29,900');
    expect(rupees(49.5)).toBe('₹49.50');
  });

  it('keeps a plain date on its own day', () => {
    expect(longDate('2026-12-30')).toBe('30 December 2026');
  });

  it('spaces Indian mobile numbers', () => {
    expect(phoneNumber('+919876543210')).toBe('+91 98765 43210');
  });

  it('compares sizes by kilo and litre, and only when that says something new', () => {
    expect(unitPrice(26, 'GRAM', 500)).toBe('₹52 per kg');
    expect(unitPrice(300, 'KG', 5)).toBe('₹60 per kg');
    expect(unitPrice(68, 'LITRE', 1)).toBeNull();
    expect(unitPrice(42, 'PIECE', 6)).toBeNull();
  });
});

describe('filters in the address bar', () => {
  it('reads them all', () => {
    expect(filtersFrom(new URLSearchParams('q= milk &brand=a&brand=b&min=10&max=99&stock=1&offer=1&diet=veg&sort=PRICE_LOW'), 'dairy')).toEqual({
      q: 'milk', category: 'dairy', brand: ['a', 'b'], minPrice: 10, maxPrice: 99, inStock: true, onOffer: true, foodType: ['VEGAN', 'VEG'], sort: 'PRICE_LOW',
    });
  });

  it('ignores values that make no sense', () => {
    const filters = filtersFrom(new URLSearchParams('min=-5&max=cheap&stock=yes&diet=keto&sort=RANDOM'));
    expect(Object.values(filters).filter((v) => v !== undefined)).toEqual([]);
  });

  it('counts every choice, but not the search or the sorting', () => {
    expect(countFilters(new URLSearchParams('q=milk&sort=NEWEST&brand=a&brand=b&offer=1&min='))).toBe(3);
  });
});
