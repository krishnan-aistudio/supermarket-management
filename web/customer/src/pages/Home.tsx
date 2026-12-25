import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router';
import { Banners } from '../components/Banners.tsx';
import { useTitle } from '../components/Layout.tsx';
import { Picture } from '../components/ProductCard.tsx';
import { ProductRail } from '../components/Rail.tsx';
import { LoadFailed } from '../components/ui.tsx';
import { homeQuery, personalHomeQuery } from '../lib/queries.ts';
import { useStore, useUser } from '../lib/shop.ts';

export function Home() {
  const user = useUser();
  const store = useStore();
  const home = useQuery(homeQuery);
  const mine = useQuery(personalHomeQuery(user?.id));
  useTitle(undefined);
  if (home.isError) return <LoadFailed error={home.error} retry={() => void home.refetch()} />;

  return (
    <div className="flex flex-col gap-11 pt-4 md:gap-14 md:pt-6">
      <h1 className="sr-only">{store?.name ?? 'Supermarket'}</h1>
      <Banners banners={home.data?.banners} />

      <section aria-label="Categories" className="shell">
        <ul className="grid grid-cols-4 gap-x-2 gap-y-5 sm:grid-cols-6 sm:gap-x-4 lg:grid-cols-12">
          {(home.data?.categories ?? Array.from({ length: 12 }, () => null)).map((category, i) => category ? (
            <li key={category.id}>
              <Link to={`/category/${category.slug}`} className="group flex flex-col items-center gap-2 text-center">
                <span className="aspect-square w-full overflow-hidden rounded-2xl bg-raised">
                  <Picture src={category.image?.thumbnailUrl} alt="" eager className="transition-transform duration-300 motion-safe:group-hover:scale-108" />
                </span>
                <span className="text-sm leading-tight font-medium text-balance group-hover:text-beet">{category.name}</span>
              </Link>
            </li>
          ) : <li key={i} className="skeleton aspect-square rounded-2xl" />)}
        </ul>
      </section>

      {user && mine.data && <ProductRail title="Buy again" products={mine.data.recentlyPurchased} />}
      <ProductRail title="Today's offers" products={home.data?.todaysOffers} more={{ to: '/products?offer=1&sort=DISCOUNT', label: 'All offers' }} />
      {user && mine.data && <ProductRail title="Your regulars" products={mine.data.frequentlyOrdered} />}
      <ProductRail title="Best sellers" products={home.data?.bestSellers} />
      {user && mine.data && <ProductRail title="Picked for you" products={mine.data.recommended} />}

      {!user && home.data && (
        <section className="shell">
          <div className="flex flex-col items-start gap-5 rounded-2xl bg-beet-soft p-6 md:flex-row md:items-center md:p-8">
            <div className="mr-auto max-w-lg">
              <h2 className="text-2xl font-bold">Sign in for a shop that knows you</h2>
              <p className="mt-1 text-quiet">See what you bought before, save your addresses and set your family's food preferences.</p>
            </div>
            <Link to="/sign-in" className="inline-flex min-h-11 items-center rounded-lg bg-beet-fill px-5 font-semibold text-white hover:bg-beet-fill-hover">
              Sign in
            </Link>
          </div>
        </section>
      )}
    </div>
  );
}
