import type { CartLine, CartView } from '@supermarket/shared';
import { keepPreviousData, useMutation, useQuery } from '@tanstack/react-query';
import { ShoppingBasket, X } from 'lucide-react';
import { Link, Navigate } from 'react-router';
import { limitOf, stepOf, Stepper, useQuantity } from '../components/CartButton.tsx';
import { useTitle } from '../components/Layout.tsx';
import { Picture } from '../components/ProductCard.tsx';
import { Totals } from '../components/Totals.tsx';
import { Button, buttonClass, ErrorNote, Field, LoadFailed } from '../components/ui.tsx';
import { useCartUpdate } from '../lib/cart.ts';
import { rupees } from '../lib/format.ts';
import { addressesQuery, cartQuery } from '../lib/queries.ts';
import { client, useUser } from '../lib/shop.ts';

export function Cart() {
  const user = useUser();
  useTitle('Cart');
  return user ? <MyCart userId={user.id} /> : <Navigate to="/sign-in?next=/cart" replace />;
}

function MyCart({ userId }: { userId: string }) {
  const { data: plain, error, isError, refetch } = useQuery(cartQuery(userId));
  const home = useQuery(addressesQuery(userId)).data?.find((address) => address.isDefault);
  // The delivery fee for the usual address, until another is chosen at checkout.
  const { data: delivered } = useQuery({ ...cartQuery(userId, home?.id), enabled: !!home, placeholderData: keepPreviousData });
  if (isError) return <LoadFailed error={error} retry={() => void refetch()} />;
  if (!plain) return <div className="shell pt-6"><div className="skeleton h-96" /></div>;
  if (plain.items.length === 0) {
    return (
      <div className="shell py-20 text-center">
        <ShoppingBasket aria-hidden size={48} strokeWidth={1.4} className="mx-auto text-quiet" />
        <h1 className="mt-4 text-2xl font-bold">Your cart is empty</h1>
        <p className="mt-1 mb-6 text-quiet">What you add stays here until you order.</p>
        <Link to="/categories" className={buttonClass()}>Start shopping</Link>
      </div>
    );
  }
  return (
    <div className="shell pt-6">
      <h1 className="mb-6 text-3xl font-bold">Cart</h1>
      <div className="grid gap-10 lg:grid-cols-[1fr_22rem] lg:gap-16">
        <ul className="self-start border-t border-line">{plain.items.map((line) => <Line key={line.variantId} line={line} />)}</ul>
        <Summary cart={home && delivered ? delivered : plain} />
      </div>
    </div>
  );
}

const PROBLEM: Record<NonNullable<CartLine['problem']>, (line: CartLine) => string> = {
  UNAVAILABLE: () => 'No longer sold. Remove it to order the rest.',
  OUT_OF_STOCK: () => 'Out of stock. Remove it to order the rest.',
  NOT_ENOUGH_STOCK: (line) => `Only ${line.availableStock} left.`,
  OVER_LIMIT: (line) => `You can order up to ${line.maxPerOrder}.`,
};

function Line({ line }: { line: CartLine }) {
  const { quantity, change } = useQuantity(line.variantId, line.quantity);
  const most = limitOf(line);
  const fixable = line.problem === 'NOT_ENOUGH_STOCK' || line.problem === 'OVER_LIMIT';
  return (
    <li className="flex gap-4 border-b border-line py-4">
      <Link to={`/product/${line.slug}`} tabIndex={-1} aria-hidden className="size-20 shrink-0 overflow-hidden rounded-xl bg-raised"><Picture src={line.image?.thumbnailUrl} alt="" /></Link>
      <div className="flex min-w-0 flex-1 flex-wrap items-start gap-x-4 gap-y-2">
        <div className="min-w-40 flex-1">
          <h2 className="leading-snug font-semibold tracking-normal"><Link to={`/product/${line.slug}`} className="hover:underline">{line.name}</Link></h2>
          <p className="text-sm text-quiet">{line.variantName}, {rupees(line.unitPrice)}</p>
          {line.problem && (
            <p className="mt-1 text-sm font-medium text-alert">
              {PROBLEM[line.problem](line)}{' '}
              {fixable && <button type="button" onClick={() => change(most)} className="underline">Change to {most}</button>}
            </p>
          )}
        </div>
        <div className="flex items-center gap-3">
          {!line.problem && <div className="w-32"><Stepper label={`${line.name}, ${line.variantName}`} {...{ quantity, change, most }} step={stepOf(line)} /></div>}
          <p className="min-w-16 text-right font-bold tabular-nums">{line.problem ? '' : rupees(line.lineTotal)}</p>
          <button type="button" aria-label={`Remove ${line.name}, ${line.variantName}`} onClick={() => change(0)}
            className="-mr-2 grid size-11 place-items-center rounded-lg text-quiet hover:bg-raised hover:text-ink"><X size={20} aria-hidden /></button>
        </div>
      </div>
    </li>
  );
}

function Summary({ cart }: { cart: CartView }) {
  const short = cart.delivery?.shortOfMinimum ?? 0;
  const toFree = cart.delivery?.shortOfFree;
  return (
    <section aria-label="Summary" className="self-start lg:sticky lg:top-28">
      <Coupon cart={cart} />
      <div className="mt-6"><Totals {...cart} coupon={cart.coupon?.code} deliveryFee={cart.delivery?.fee} saved={cart.mrpTotal - cart.itemsTotal} /></div>
      {short > 0 ? <p className="mt-4 rounded-lg bg-raised px-4 py-3">Add {rupees(short)} more to order. The smallest order is {rupees(cart.delivery!.minOrderValue)}.</p>
        : toFree ? <p className="mt-4 rounded-lg bg-raised px-4 py-3">Add {rupees(toFree)} more for free delivery.</p> : null}
      {cart.canCheckout
        ? <Link to="/checkout" className={buttonClass('solid', 'mt-5 min-h-13 w-full text-lg')}>Go to checkout</Link>
        : <Button disabled className="mt-5 min-h-13 w-full text-lg">Go to checkout</Button>}
    </section>
  );
}

function Coupon({ cart }: { cart: CartView }) {
  const update = useCartUpdate();
  const apply = useMutation({
    mutationFn: async (code: string) => (await client.POST('/api/v1/cart/coupon', { body: { code } })).data!,
    onSuccess: update,
  });
  const remove = useMutation({
    mutationFn: async () => (await client.DELETE('/api/v1/cart/coupon')).data!,
    onSuccess: update,
  });
  if (cart.coupon) {
    return (
      <div className="flex items-start gap-3 rounded-xl border border-line py-2 pr-2 pl-4">
        <div className="flex-1 py-1.5">
          <p className="font-bold">{cart.coupon.code}</p>
          <p className={`text-sm ${cart.coupon.problem ? 'text-alert' : 'text-quiet'}`}>{cart.coupon.problem ?? cart.coupon.description}</p>
        </div>
        <Button look="plain" className="px-3!" busy={remove.isPending} onClick={() => remove.mutate()}>Remove</Button>
      </div>
    );
  }
  return (
    <form className="flex flex-col gap-2" onSubmit={(e) => { e.preventDefault(); apply.mutate(String(new FormData(e.currentTarget).get('code')).trim()); }}>
      <div className="flex items-end gap-2">
        <div className="flex-1"><Field label="Coupon code" name="code" required maxLength={30} autoComplete="off" className="uppercase" /></div>
        <Button type="submit" look="soft" busy={apply.isPending}>Apply</Button>
      </div>
      <ErrorNote error={apply.error} />
    </form>
  );
}
