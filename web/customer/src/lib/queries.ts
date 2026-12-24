import type { operations } from '@supermarket/shared';
import { infiniteQueryOptions, keepPreviousData, queryOptions } from '@tanstack/react-query';
import { client } from './shop.ts';

export type ProductFilters = Omit<NonNullable<operations['products']['parameters']['query']>, 'page' | 'size'>;
export type FoodType = NonNullable<ProductFilters['foodType']>[number];
export type ProductSort = NonNullable<ProductFilters['sort']>;

const MINUTE = 60_000;

export const homeQuery = queryOptions({
  queryKey: ['home'],
  queryFn: async ({ signal }) => (await client.GET('/api/v1/home', { signal })).data!,
});

/** Keyed by customer, so that the next person to sign in on this device never sees someone else's shopping. */
export const personalHomeQuery = (userId: string | undefined) =>
  queryOptions({
    queryKey: ['mine', userId, 'home'],
    queryFn: async ({ signal }) => (await client.GET('/api/v1/home/personal', { signal })).data!,
    enabled: !!userId,
  });

export const categoriesQuery = queryOptions({
  queryKey: ['categories'],
  queryFn: async ({ signal }) => (await client.GET('/api/v1/categories', { signal })).data!,
  staleTime: 10 * MINUTE,
});

export const brandsQuery = (category: string | undefined) =>
  queryOptions({
    queryKey: ['brands', category],
    queryFn: async ({ signal }) => (await client.GET('/api/v1/brands', { signal, params: { query: { category } } })).data!,
    staleTime: 10 * MINUTE,
  });

export const productsQuery = (filters: ProductFilters) =>
  infiniteQueryOptions({
    queryKey: ['products', filters],
    queryFn: async ({ signal, pageParam }) =>
      (await client.GET('/api/v1/products', { signal, params: { query: { ...filters, page: pageParam, size: 24 } } })).data!,
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
    placeholderData: keepPreviousData,
  });

export const suggestionsQuery = (q: string) =>
  queryOptions({
    queryKey: ['suggestions', q],
    queryFn: async ({ signal }) => (await client.GET('/api/v1/products', { signal, params: { query: { q, size: 6 } } })).data!,
    enabled: q.length >= 2,
    placeholderData: keepPreviousData,
  });

export const productQuery = (slug: string) =>
  queryOptions({
    queryKey: ['product', slug],
    queryFn: async ({ signal }) =>
      (await client.GET('/api/v1/products/{idOrSlug}', { signal, params: { path: { idOrSlug: slug } } })).data!,
  });

export const similarQuery = (slug: string) =>
  queryOptions({
    queryKey: ['product', slug, 'similar'],
    queryFn: async ({ signal }) =>
      (await client.GET('/api/v1/products/{idOrSlug}/similar', { signal, params: { path: { idOrSlug: slug } } })).data!,
  });

export const profileQuery = (userId: string) =>
  queryOptions({
    queryKey: ['mine', userId, 'profile'],
    queryFn: async ({ signal }) => (await client.GET('/api/v1/customers/me/profile', { signal })).data!,
  });

export const addressesQuery = (userId: string) =>
  queryOptions({
    queryKey: ['mine', userId, 'addresses'],
    queryFn: async ({ signal }) => (await client.GET('/api/v1/customers/me/addresses', { signal })).data!,
  });
