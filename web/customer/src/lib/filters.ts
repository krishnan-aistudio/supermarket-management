import type { FoodType, ProductFilters, ProductSort } from './queries.ts';

export const SORTS: Record<ProductSort, string> = {
  RELEVANCE: 'Best match',
  PRICE_LOW: 'Price: low to high',
  PRICE_HIGH: 'Price: high to low',
  DISCOUNT: 'Biggest discount',
  NEWEST: 'Newest first',
};

/** The diets a customer can filter by, each with everything that fits it. */
export const DIETS: Record<string, { label: string; foodTypes: FoodType[] }> = {
  veg: { label: 'Vegetarian', foodTypes: ['VEGAN', 'VEG'] },
  vegan: { label: 'Vegan', foodTypes: ['VEGAN'] },
  egg: { label: 'Vegetarian and egg', foodTypes: ['VEGAN', 'VEG', 'EGG'] },
  nonveg: { label: 'Meat and seafood only', foodTypes: ['NON_VEG'] },
};

const amount = (value: string | null) => {
  const number = Number(value);
  return value && Number.isFinite(number) && number >= 0 ? number : undefined;
};

/** The address bar holds the filters, so a list can be shared, bookmarked and returned to with the back button. */
export function filtersFrom(params: URLSearchParams, category?: string): ProductFilters {
  const sort = params.get('sort') as ProductSort | null;
  const diet = DIETS[params.get('diet') ?? ''];
  return {
    q: params.get('q')?.trim().slice(0, 100) || undefined,
    category,
    brand: params.getAll('brand').length ? params.getAll('brand') : undefined,
    minPrice: amount(params.get('min')),
    maxPrice: amount(params.get('max')),
    inStock: params.get('stock') === '1' || undefined,
    onOffer: params.get('offer') === '1' || undefined,
    foodType: diet?.foodTypes,
    sort: sort && sort in SORTS && sort !== 'RELEVANCE' ? sort : undefined,
  };
}

export const FILTER_KEYS = ['brand', 'min', 'max', 'stock', 'offer', 'diet'] as const;

export function countFilters(params: URLSearchParams): number {
  return FILTER_KEYS.reduce((total, key) => total + params.getAll(key).filter(Boolean).length, 0);
}
