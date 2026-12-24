import { createApi, type StoreResponse } from '@supermarket/shared';
import { useSyncExternalStore } from 'react';
import { useQuery } from '@tanstack/react-query';

declare global {
  interface Window {
    SHOP_CONFIG?: { googleMapsApiKey?: string };
  }
}

export const { client, session } = createApi(window.location.origin, 'supermarket.customer.session');

export const googleMapsApiKey: string = window.SHOP_CONFIG?.googleMapsApiKey || import.meta.env.VITE_GOOGLE_MAPS_API_KEY || '';

/** The signed-in customer, or null. Follows sign-ins and sign-outs in other tabs. */
export function useUser() {
  return useSyncExternalStore(session.subscribe, session.get)?.user ?? null;
}

export function useStore(): StoreResponse | undefined {
  return useQuery({
    queryKey: ['store'],
    queryFn: async () => (await client.GET('/api/v1/store')).data!,
    staleTime: Infinity,
    retry: false,
  }).data;
}
