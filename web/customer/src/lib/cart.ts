import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import type { CartView } from '@supermarket/shared';
import { cartQuery } from './queries.ts';
import { client, useUser } from './shop.ts';

/** What the signed-in customer has in the cart. Undefined for visitors, and until it is loaded. */
export function useCart(): CartView | undefined {
  return useQuery(cartQuery(useUser()?.id)).data;
}

/** Shows a changed cart everywhere. Totals with delivery are worked out again when a page needs them. */
export function useCartUpdate() {
  const queries = useQueryClient();
  const userId = useUser()?.id;
  return (cart: CartView | undefined) => {
    const { queryKey } = cartQuery(userId);
    if (cart) queries.setQueryData(queryKey, cart);
    return queries.invalidateQueries({ queryKey, predicate: (query) => !cart || query.queryKey.length > queryKey.length });
  };
}

export function useSetQuantity(variantId: string) {
  const update = useCartUpdate();
  return useMutation({
    // One after the other, so that the last tap wins.
    scope: { id: 'cart' },
    mutationFn: async (quantity: number) =>
      (await client.PUT('/api/v1/cart/items/{variantId}', { params: { path: { variantId } }, body: { quantity } })).data!,
    onSuccess: (cart) => void update(cart),
  });
}
