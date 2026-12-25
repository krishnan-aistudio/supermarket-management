import { Minus, Plus } from 'lucide-react';
import { useState } from 'react';
import { useLocation, useNavigate } from 'react-router';
import { useCart, useSetQuantity } from '../lib/cart.ts';
import { useUser } from '../lib/shop.ts';
import { notify } from './Notices.tsx';
import { Button, messageOf } from './ui.tsx';

interface Sold {
  id: string;
  name: string;
  availableStock: number;
  maxPerOrder?: number;
  soldByWeight: boolean;
}

/** "Add" for a product that is not in the cart, and a stepper for one that is. */
export function CartButton({ name, variant, large = false }: { name: string; variant: Sold; large?: boolean }) {
  const user = useUser();
  const line = useCart()?.items.find((item) => item.variantId === variant.id);
  const { quantity, change } = useQuantity(variant.id, line?.quantity ?? 0);
  const navigate = useNavigate();
  const { pathname, search } = useLocation();
  if (quantity > 0) {
    return <Stepper label={`${name}, ${variant.name}`} {...{ quantity, change, large }} most={limitOf(variant)} step={stepOf(variant)} />;
  }
  return (
    <Button look={large ? 'solid' : 'soft'} className={large ? 'min-h-13 w-full text-lg' : 'w-full'} disabled={variant.availableStock <= 0}
      aria-label={`Add ${name}, ${variant.name} to cart`}
      onClick={() => (user ? change(Math.min(1, limitOf(variant))) : void navigate(`/sign-in?next=${encodeURIComponent(pathname + search)}`))}>
      {variant.availableStock <= 0 ? 'Out of stock' : large ? 'Add to cart' : 'Add'}
    </Button>
  );
}

export const limitOf = ({ availableStock, maxPerOrder }: Pick<Sold, 'availableStock' | 'maxPerOrder'>) =>
  Math.min(availableStock, maxPerOrder ?? Infinity);

/** Loose goods go in halves, such as half a kilo. */
export const stepOf = ({ soldByWeight }: Pick<Sold, 'soldByWeight'>) => (soldByWeight ? 0.5 : 1);

/** Shows what was tapped at once, and goes back to what the server says when the last request is done. */
export function useQuantity(variantId: string, saved: number) {
  const [wanted, setWanted] = useState<number | null>(null);
  const save = useSetQuantity(variantId);
  const change = (quantity: number) => {
    setWanted(quantity);
    save.mutate(quantity, {
      // Called for the latest change only.
      onSettled: () => setWanted(null),
      onError: (error) => notify(messageOf(error)),
    });
  };
  return { quantity: wanted ?? saved, change };
}

export function Stepper({ label, quantity, most, step, change, large = false }: {
  label: string; quantity: number; most: number; step: number; change: (quantity: number) => void; large?: boolean;
}) {
  const size = large ? 'size-13' : 'size-11';
  return (
    <div role="group" aria-label={label} className="flex items-center justify-between rounded-lg bg-beet-fill text-white">
      <button type="button" aria-label={quantity > step ? 'One less' : 'Remove from cart'} onClick={() => change(Math.max(0, quantity - step))}
        className={`grid ${size} place-items-center rounded-lg hover:bg-beet-fill-hover`}><Minus size={18} aria-hidden strokeWidth={2.5} /></button>
      <output className="min-w-8 text-center font-bold tabular-nums">{quantity}</output>
      <button type="button" aria-label="One more" disabled={quantity + step > most} onClick={() => change(quantity + step)}
        className={`grid ${size} place-items-center rounded-lg hover:bg-beet-fill-hover disabled:opacity-40`}><Plus size={18} aria-hidden strokeWidth={2.5} /></button>
    </div>
  );
}
