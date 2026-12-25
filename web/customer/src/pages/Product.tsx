import { ApiError, type ProductDetail, type VariantView } from '@supermarket/shared';
import { useQuery } from '@tanstack/react-query';
import { Check, ChevronRight } from 'lucide-react';
import { type ReactNode, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import { CartButton } from '../components/CartButton.tsx';
import { useTitle } from '../components/Layout.tsx';
import { FoodMark, OfferTag, Picture, Price } from '../components/ProductCard.tsx';
import { ProductRail } from '../components/Rail.tsx';
import { LoadFailed } from '../components/ui.tsx';
import { foodLabel, longDate, rupees, unitPrice } from '../lib/format.ts';
import { productQuery, similarQuery } from '../lib/queries.ts';
import { NotFound } from './NotFound.tsx';

export function Product() {
  const { slug = '' } = useParams();
  const { data, error, isError, refetch } = useQuery(productQuery(slug));
  const similar = useQuery({ ...similarQuery(slug), enabled: !!data });
  useTitle(data?.name);
  if (isError) {
    return error instanceof ApiError && error.status === 404 ? <NotFound what="This product is no longer sold" /> : <LoadFailed error={error} retry={() => void refetch()} />;
  }
  return (
    <div className="flex flex-col gap-16 pt-5">
      {data ? <Details key={data.id} product={data} /> : <Skeleton />}
      {data && <ProductRail title={`More from ${data.category.name.toLowerCase()}`} products={similar.data} />}
    </div>
  );
}

function Details({ product }: { product: ProductDetail }) {
  const [params, setParams] = useSearchParams();
  const variant = product.variants.find((v) => v.sku === params.get('size')) ?? product.variants[0];
  // A picture of the chosen size comes first.
  const pictures = [...product.images].sort((a, b) => Number(b.variantId === variant?.id) - Number(a.variantId === variant?.id));
  const [shown, setShown] = useState<string | null>(null);
  const main = pictures.find((p) => p.url === shown) ?? pictures[0];
  if (!variant) return null;
  const trail = [product.parentCategory, product.category].filter((c) => !!c);

  return (
    <div className="shell">
      <nav aria-label="Breadcrumb" className="mb-4 text-sm text-quiet">
        <ol className="flex flex-wrap items-center gap-1">
          <li><Link to="/" className="hover:text-ink">Home</Link></li>
          {trail.map((c) => (
            <li key={c.slug} className="flex items-center gap-1">
              <ChevronRight size={14} aria-hidden /><Link to={`/category/${c.slug}`} className="hover:text-ink">{c.name}</Link>
            </li>
          ))}
        </ol>
      </nav>
      <div className="grid gap-8 md:grid-cols-2 lg:gap-16">
        <div className="md:sticky md:top-28 md:self-start">
          <div className="aspect-square overflow-hidden rounded-2xl bg-raised"><Picture src={main?.url} alt={main?.altText ?? ''} eager /></div>
          {pictures.length > 1 && (
            <ul className="mt-3 flex flex-wrap gap-2">
              {pictures.map((picture, i) => (
                <li key={picture.url}>
                  <button type="button" aria-label={`Picture ${i + 1}`} aria-pressed={picture === main} onClick={() => setShown(picture.url)}
                    className="size-16 overflow-hidden rounded-lg border-2 border-transparent aria-pressed:border-beet">
                    <Picture src={picture.thumbnailUrl} alt="" />
                  </button>
                </li>
              ))}
            </ul>
          )}
        </div>

        <div>
          {product.brand && (
            <Link to={`/products?brand=${product.brand.slug}`} className="font-semibold text-beet hover:underline">{product.brand.name}</Link>
          )}
          <h1 className="text-3xl leading-tight font-bold md:text-4xl">{product.name}</h1>
          {product.foodType && (
            <p className="mt-2 flex items-center gap-2 text-quiet"><FoodMark type={product.foodType} size={16} /><span aria-hidden>{foodLabel[product.foodType]}</span></p>
          )}

          <div className="mt-6 flex flex-wrap items-center gap-3">
            <Price price={variant.sellingPrice} mrp={variant.mrp} large />
            {variant.discountPercent > 0 && <OfferTag percent={variant.discountPercent} />}
          </div>
          <p className="text-sm text-quiet">
            {[unitPrice(variant.sellingPrice, variant.unit, variant.unitQuantity), 'Includes all taxes'].filter(Boolean).join('. ')}
          </p>
          <Stock variant={variant} />

          {product.variants.length > 1 && (
            <fieldset className="mt-7">
              <legend className="mb-2 font-bold">Choose a size</legend>
              <div className="flex flex-wrap gap-2">
                {product.variants.map((v) => (
                  <label key={v.id} className="flex min-w-32 cursor-pointer flex-col rounded-xl border-2 border-line px-4 py-2.5 has-checked:border-beet has-checked:bg-beet-soft has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-beet">
                    <input type="radio" name="size" className="sr-only" checked={v === variant}
                      onChange={() => setParams({ size: v.sku }, { replace: true, preventScrollReset: true })} />
                    <span className="font-semibold">{v.name}</span>
                    <span className="text-sm text-quiet tabular-nums">{v.availableStock > 0 ? rupees(v.sellingPrice) : 'Out of stock'}</span>
                  </label>
                ))}
              </div>
            </fieldset>
          )}

          <div className="mt-7 max-w-72"><CartButton key={variant.id} name={product.name} variant={variant} large /></div>

          {product.description && <p className="mt-7 max-w-prose text-lg leading-relaxed whitespace-pre-line">{product.description}</p>}

          <dl className="mt-7 border-t border-line">
            <Fact name="Pack size">{variant.name}</Fact>
            {variant.earliestExpiry && <Fact name="Best before">{longDate(variant.earliestExpiry)} or later</Fact>}
            {variant.maxPerOrder ? <Fact name="Limit">{variant.maxPerOrder} per order</Fact> : null}
            <Fact name="GST">{product.gstRate > 0 ? `${product.gstRate}%, included in the price` : 'Exempt'}</Fact>
            <Fact name="Item code">{variant.sku}</Fact>
            {variant.barcode && <Fact name="Barcode">{variant.barcode}</Fact>}
          </dl>
        </div>
      </div>
    </div>
  );
}

function Stock({ variant }: { variant: VariantView }) {
  const left = variant.availableStock;
  if (left <= 0) return <p className="mt-3 font-semibold text-alert">Out of stock</p>;
  return (
    <p className="mt-3 flex items-center gap-1.5 font-semibold text-leaf">
      <Check size={18} aria-hidden strokeWidth={3} />{left <= 10 ? `Only ${left} left` : `In stock, ${left} available`}
    </p>
  );
}

function Fact({ name, children }: { name: string; children: ReactNode }) {
  return (
    <div className="flex gap-4 border-b border-line py-2.5">
      <dt className="w-28 shrink-0 text-quiet">{name}</dt><dd className="min-w-0 break-words tabular-nums">{children}</dd>
    </div>
  );
}

function Skeleton() {
  return (
    <div aria-hidden className="shell grid gap-8 md:grid-cols-2 lg:gap-16">
      <div className="skeleton aspect-square rounded-2xl" />
      <div className="flex flex-col gap-4"><div className="skeleton h-10 w-2/3" /><div className="skeleton h-9 w-1/3" /><div className="skeleton h-28" /></div>
    </div>
  );
}
