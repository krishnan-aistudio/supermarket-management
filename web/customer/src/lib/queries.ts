import type { CartView, OrderDetail, operations } from '@supermarket/shared';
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

export type DeliveryType = 'STANDARD' | 'EXPRESS';

/** With an address, the total includes delivery there. */
export const cartQuery = (userId: string | undefined, addressId?: string, deliveryType: DeliveryType = 'STANDARD') =>
  queryOptions({
    queryKey: ['mine', userId, 'cart', ...(addressId ? [addressId, deliveryType] : [])],
    queryFn: async ({ signal }): Promise<CartView> =>
      (await client.GET('/api/v1/cart', { signal, params: { query: { addressId, deliveryType } } })).data!,
    enabled: !!userId,
  });

export const checkoutQuery = (userId: string, addressId: string | undefined) =>
  queryOptions({
    queryKey: ['mine', userId, 'checkout', addressId],
    queryFn: async ({ signal }) =>
      (await client.GET('/api/v1/checkout/options', { signal, params: { query: { addressId: addressId! } } })).data!,
    enabled: !!addressId,
    // Delivery times fill up.
    refetchInterval: MINUTE,
  });

export const ordersQuery = (userId: string) =>
  infiniteQueryOptions({
    queryKey: ['mine', userId, 'orders'],
    queryFn: async ({ signal, pageParam }) =>
      (await client.GET('/api/v1/orders/my-orders', { signal, params: { query: { page: pageParam, size: 10 } } })).data!,
    initialPageParam: 0,
    getNextPageParam: (last) => (last.page + 1 < last.totalPages ? last.page + 1 : undefined),
  });

const FINAL: OrderDetail['status'][] = ['DELIVERED', 'RETURNED', 'CANCELLED'];

export const orderQuery = (userId: string, id: string) =>
  queryOptions({
    queryKey: ['mine', userId, 'order', id],
    queryFn: async ({ signal }) => (await client.GET('/api/v1/orders/{id}', { signal, params: { path: { id } } })).data!,
    refetchInterval: ({ state }) => (!state.data || FINAL.includes(state.data.status) ? false : state.data.payBefore ? 5_000 : 30_000),
  });
