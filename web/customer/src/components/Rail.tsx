import type { ProductCard as Product } from '@supermarket/shared';
import { ChevronLeft, ChevronRight } from 'lucide-react';
import { type ReactNode, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router';
import { CardSkeleton, ProductCard } from './ProductCard.tsx';

/** A titled row of products that scrolls sideways. Shows nothing when there is nothing to show. */
export function ProductRail({ title, products, more }: { title: string; products: Product[] | undefined; more?: { to: string; label: string } }) {
  if (products?.length === 0) return null;
  return (
    <Rail title={title} more={more} columns="auto-cols-[42%] sm:auto-cols-[28%] lg:auto-cols-[17.8%]">
      {products ? products.map((p) => <ProductCard key={p.id} product={p} />) : Array.from({ length: 6 }, (_, i) => <CardSkeleton key={i} />)}
    </Rail>
  );
}

function Rail({ title, more, columns, children }: { title: string; more?: { to: string; label: string }; columns: string; children: ReactNode }) {
  const track = useRef<HTMLDivElement>(null);
  const [ends, setEnds] = useState({ start: true, end: true });

  useEffect(() => {
    const element = track.current;
    if (!element) return;
    const measure = () => setEnds({
      start: element.scrollLeft < 8,
      end: element.scrollLeft + element.clientWidth > element.scrollWidth - 8,
    });
    measure();
    element.addEventListener('scroll', measure, { passive: true });
    const observer = new ResizeObserver(measure);
    observer.observe(element);
    return () => {
      element.removeEventListener('scroll', measure);
      observer.disconnect();
    };
  }, [children]);

  const move = (direction: 1 | -1) =>
    track.current?.scrollBy({ left: direction * track.current.clientWidth * 0.8, behavior: 'smooth' });

  return (
    <section className="shell" aria-label={title}>
      <div className="mb-4 flex items-end gap-4">
        <h2 className="mr-auto text-2xl leading-tight font-bold md:text-[1.75rem]">{title}</h2>
        {more && <Link to={more.to} className="py-1 font-semibold text-beet hover:underline">{more.label}</Link>}
        {!(ends.start && ends.end) && (
          <div className="hidden gap-1 md:flex">
            <Arrow label={`Back in ${title}`} disabled={ends.start} onClick={() => move(-1)}><ChevronLeft /></Arrow>
            <Arrow label={`More in ${title}`} disabled={ends.end} onClick={() => move(1)}><ChevronRight /></Arrow>
          </div>
        )}
      </div>
      <div ref={track} className={`rail -mx-4 scroll-px-4 gap-3 px-4 pb-1 sm:gap-5 md:mx-0 md:scroll-px-0 md:px-0 ${columns}`}>{children}</div>
    </section>
  );
}

function Arrow({ label, disabled, onClick, children }: { label: string; disabled: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button type="button" aria-label={label} disabled={disabled} onClick={onClick}
      className="grid size-10 place-items-center rounded-lg text-beet hover:bg-beet-soft disabled:text-line disabled:hover:bg-transparent">
      {children}
    </button>
  );
}
