import type { ProductCard as Product } from '@supermarket/shared';
import { ImageOff } from 'lucide-react';
import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { foodLabel, rupees } from '../lib/format.ts';
import type { FoodType } from '../lib/queries.ts';
import { CartButton } from './CartButton.tsx';

/** The square-and-dot mark that Indian food packs carry: green for vegetarian, brown for not. */
export function FoodMark({ type, size = 14 }: { type: FoodType; size?: number }) {
  const colour = { VEGAN: '#12833f', VEG: '#12833f', EGG: '#c98a00', NON_VEG: '#9c3515' }[type];
  return (
    <svg role="img" aria-label={foodLabel[type]} width={size} height={size} viewBox="0 0 14 14" className="shrink-0">
      <rect x="1" y="1" width="12" height="12" rx="1.5" fill="#fff" stroke={colour} strokeWidth="1.6" />
      {type === 'NON_VEG' ? <path d="M7 3.6 10.6 10H3.4z" fill={colour} /> : <circle cx="7" cy="7" r="3" fill={colour} />}
    </svg>
  );
}

export function Price({ price, mrp, large = false }: { price: number; mrp: number; large?: boolean }) {
  return (
    <p className={`flex flex-wrap items-baseline gap-x-2 tabular-nums ${large ? 'text-3xl' : 'text-lg'}`}>
      <span className="font-bold">{rupees(price)}</span>
      {price < mrp && (
        <s className={`text-quiet ${large ? 'text-lg' : 'text-sm'}`}><span className="sr-only">MRP </span>{rupees(mrp)}</s>
      )}
    </p>
  );
}

export function OfferTag({ percent }: { percent: number }) {
  return <span className="rounded-md bg-marigold px-1.5 py-0.5 text-sm font-bold text-on-marigold tabular-nums">{percent}% off</span>;
}

export function Picture({ src, alt, className = '', eager = false }: { src?: string | null; alt: string; className?: string; eager?: boolean }) {
  return src
    ? <img src={src} alt={alt} loading={eager ? 'eager' : 'lazy'} decoding="async" className={`size-full object-cover ${className}`} />
    : <span className="grid size-full place-items-center text-quiet"><ImageOff aria-hidden size={28} strokeWidth={1.5} /></span>;
}

export function ProductCard({ product }: { product: Product }) {
  const shown = product.variants[0];
  if (!shown) return null;
  const others = product.variants.length - 1;
  return (
    <article className="group relative flex min-w-0 flex-col">
      <div className="relative aspect-square overflow-hidden rounded-xl bg-raised">
        <Picture src={product.image?.thumbnailUrl} alt=""
          className={`transition-transform duration-300 motion-safe:group-hover:scale-105 ${product.inStock ? '' : 'opacity-45 grayscale'}`} />
        {shown.discountPercent > 0 && product.inStock && <span className="absolute top-2 left-2"><OfferTag percent={shown.discountPercent} /></span>}
        {!product.inStock && (
          <span className="absolute inset-x-2 bottom-2 rounded-md bg-page px-2 py-1 text-center text-sm font-semibold">Out of stock</span>
        )}
      </div>
      <div className="mt-2.5 flex items-start gap-1.5">
        <h3 className="min-w-0 flex-1 leading-snug font-semibold tracking-normal">
          <Link to={`/product/${product.slug}`} className="after:absolute after:inset-0 after:rounded-xl focus-visible:outline-none focus-visible:after:outline-2 focus-visible:after:outline-offset-4 focus-visible:after:outline-beet">
            {product.name}
          </Link>
        </h3>
        {product.foodType && <span className="mt-1"><FoodMark type={product.foodType} /></span>}
      </div>
      <p className="text-sm text-quiet">
        {shown.name}{others > 0 && `, ${others} more ${others === 1 ? 'size' : 'sizes'}`}
      </p>
      <div className="mt-auto pt-1"><Price price={shown.sellingPrice} mrp={shown.mrp} /></div>
      {/* Above the link that covers the card. */}
      <div className="relative z-10 mt-2"><CartButton name={product.name} variant={shown} /></div>
    </article>
  );
}

const GRID = 'grid grid-cols-2 gap-x-3 gap-y-7 sm:grid-cols-3 sm:gap-x-5 lg:grid-cols-4';

export function ProductGrid({ children }: { children: ReactNode }) {
  return <div className={GRID}>{children}</div>;
}

export function CardSkeleton() {
  return (
    <div aria-hidden>
      <div className="skeleton aspect-square rounded-xl" />
      <div className="skeleton mt-3 h-5 w-4/5" />
      <div className="skeleton mt-2 h-5 w-1/3" />
    </div>
  );
}
