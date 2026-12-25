import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import { SlidersHorizontal } from 'lucide-react';
import { type ReactNode, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router';
import { useTitle } from '../components/Layout.tsx';
import { CardSkeleton, ProductCard, ProductGrid } from '../components/ProductCard.tsx';
import { Button, Check, Dialog, LoadFailed } from '../components/ui.tsx';
import { countFilters, DIETS, FILTER_KEYS, filtersFrom, SORTS } from '../lib/filters.ts';
import { brandsQuery, categoriesQuery, productsQuery } from '../lib/queries.ts';

/** A category, a search or all offers: the same list with a different start. */
export function Products() {
  const { slug } = useParams();
  const [params, setParams] = useSearchParams();
  const [filtering, setFiltering] = useState(false);
  const filters = filtersFrom(params, slug);
  const list = useInfiniteQuery(productsQuery(filters));
  const categories = useQuery(categoriesQuery).data;
  const parent = categories?.find((c) => c.slug === slug || c.children.some((child) => child.slug === slug));
  const category = parent?.slug === slug ? parent : parent?.children.find((child) => child.slug === slug);

  const heading = category?.name ?? (filters.q ? `Results for “${filters.q}”` : filters.onOffer ? 'Offers' : slug ? '' : 'All products');
  useTitle(heading);

  const change = (update: (next: URLSearchParams) => void) => {
    const next = new URLSearchParams(params);
    update(next);
    setParams(next, { replace: true, preventScrollReset: true });
  };
  const clear = () => change((next) => FILTER_KEYS.forEach((key) => next.delete(key)));

  if (list.isError && !list.data) return <LoadFailed error={list.error} retry={() => void list.refetch()} />;
  const total = list.data?.pages[0]?.totalItems;
  const products = list.data?.pages.flatMap((page) => page.items) ?? [];
  const active = countFilters(params);
  const panel = <Filters key={params.toString()} params={params} category={slug} change={change} />;

  return (
    <div className="shell pt-6">
      <div className="mb-5 flex flex-wrap items-end gap-x-6 gap-y-3">
        <div className="mr-auto min-w-0">
          <h1 className="text-3xl leading-tight font-bold break-words">{heading || <span className="skeleton inline-block h-8 w-48" />}</h1>
          <p aria-live="polite" className="text-quiet">{total === undefined ? 'Loading…' : `${total} ${total === 1 ? 'product' : 'products'}`}</p>
        </div>
        <button type="button" onClick={() => setFiltering(true)}
          className="flex min-h-11 items-center gap-2 rounded-lg border border-line px-4 font-medium lg:hidden">
          <SlidersHorizontal size={18} aria-hidden />Filters{active > 0 && ` (${active})`}
        </button>
        <label className="flex min-h-11 items-center gap-2">
          <span className="sr-only sm:not-sr-only sm:text-quiet">Sort by</span>
          <select value={filters.sort ?? 'RELEVANCE'} className="min-h-11 rounded-lg border border-line bg-page px-3 font-medium"
            onChange={(e) => change((next) => next.set('sort', e.target.value))}>
            {Object.entries(SORTS).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
          </select>
        </label>
      </div>

      {parent && parent.children.length > 0 && (
        <nav aria-label={`Inside ${parent.name}`} className="mb-6 flex flex-wrap gap-2">
          {[{ ...parent, name: 'All' }, ...parent.children].map((c) => (
            <Link key={c.id} to={`/category/${c.slug}`} aria-current={c.slug === slug ? 'page' : undefined}
              className="rounded-lg bg-raised px-4 py-2 font-medium aria-[current]:bg-beet-fill aria-[current]:text-white">{c.name}</Link>
          ))}
        </nav>
      )}

      <div className="grid gap-10 lg:grid-cols-[14rem_1fr]">
        <aside aria-label="Filters" className="hidden lg:block">
          {panel}
          {active > 0 && <Button look="plain" onClick={clear} className="mt-4 -ml-5">Clear filters</Button>}
        </aside>
        <div>
          {list.data && products.length === 0 ? (
            <div className="rounded-2xl bg-raised p-8">
              <h2 className="text-xl font-bold">Nothing matches</h2>
              <p className="mt-1 mb-5 text-quiet">
                {active > 0 ? 'Try removing a filter.' : filters.q ? 'Check the spelling, or try a simpler word such as “rice”.' : 'We are still filling this shelf.'}
              </p>
              {active > 0 ? <Button onClick={clear}>Clear filters</Button>
                : <Link to="/categories" className="font-semibold text-beet hover:underline">Browse categories</Link>}
            </div>
          ) : (
            <div className={list.isPlaceholderData ? 'opacity-50 transition-opacity' : ''}>
              <ProductGrid>
                {products.map((p) => <ProductCard key={p.id} product={p} />)}
                {(list.isPending || list.isFetchingNextPage) && Array.from({ length: 8 }, (_, i) => <CardSkeleton key={i} />)}
              </ProductGrid>
              {list.hasNextPage && (
                <div className="mt-10 text-center">
                  <Button look="soft" busy={list.isFetchingNextPage} onClick={() => void list.fetchNextPage()}>Show more</Button>
                </div>
              )}
            </div>
          )}
        </div>
      </div>

      {filtering && (
        <Dialog title="Filters" onClose={() => setFiltering(false)}>
          {panel}
          <div className="sticky -bottom-5 -mx-5 mt-6 -mb-5 flex gap-3 border-t border-line bg-page p-4">
            <Button look="soft" className="flex-1" onClick={clear}>Clear</Button>
            <Button className="flex-1" onClick={() => setFiltering(false)}>
              {total === undefined ? 'Show products' : `Show ${total} ${total === 1 ? 'product' : 'products'}`}
            </Button>
          </div>
        </Dialog>
      )}
    </div>
  );
}

function Filters({ params, category, change }: {
  params: URLSearchParams;
  category: string | undefined;
  change: (update: (next: URLSearchParams) => void) => void;
}) {
  const brands = useQuery(brandsQuery(category)).data ?? [];
  const chosen = params.getAll('brand');
  const toggle = (key: string) => () => change((next) => (next.get(key) === '1' ? next.delete(key) : next.set(key, '1')));
  return (
    <div className="flex flex-col gap-7">
      <div>
        <Check label="In stock" checked={params.get('stock') === '1'} onChange={toggle('stock')} />
        <Check label="On offer" checked={params.get('offer') === '1'} onChange={toggle('offer')} />
      </div>
      <Group title="Diet">
        {Object.entries(DIETS).map(([value, { label }]) => (
          <Check key={value} label={label} checked={params.get('diet') === value}
            onChange={(e) => change((next) => (e.target.checked ? next.set('diet', value) : next.delete('diet')))} />
        ))}
      </Group>
      <Group title="Price">
        <form className="mt-1 flex items-center gap-2" onSubmit={(e) => {
          e.preventDefault();
          const form = new FormData(e.currentTarget);
          change((next) => (['min', 'max'] as const).forEach((key) => {
            const value = String(form.get(key));
            if (value) next.set(key, value);
            else next.delete(key);
          }));
        }}>
          {(['min', 'max'] as const).map((key) => (
            <input key={key} name={key} type="number" min={0} step="any" inputMode="decimal" defaultValue={params.get(key) ?? ''}
              placeholder={key === 'min' ? '₹ Min' : '₹ Max'} aria-label={key === 'min' ? 'Lowest price' : 'Highest price'}
              className="h-11 w-full min-w-0 rounded-lg border border-line bg-page px-2.5" />
          ))}
          <Button look="soft" type="submit" className="px-4!">Go</Button>
        </form>
      </Group>
      {brands.length > 0 && (
        <Group title="Brand">
          {brands.map((brand) => (
            <Check key={brand.id} label={brand.name} checked={chosen.includes(brand.slug)} onChange={(e) => change((next) => {
              next.delete('brand');
              (e.target.checked ? [...chosen, brand.slug] : chosen.filter((b) => b !== brand.slug)).forEach((b) => next.append('brand', b));
            })} />
          ))}
        </Group>
      )}
    </div>
  );
}

function Group({ title, children }: { title: string; children: ReactNode }) {
  return <fieldset><legend className="mb-1 font-bold">{title}</legend>{children}</fieldset>;
}
