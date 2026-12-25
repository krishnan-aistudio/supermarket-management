import { House, LayoutGrid, ShoppingBasket, Tag, User } from 'lucide-react';
import { useEffect } from 'react';
import { Link, NavLink, Outlet, ScrollRestoration, useLocation } from 'react-router';
import { phoneNumber } from '../lib/format.ts';
import { useStore, useUser } from '../lib/shop.ts';
import { useCart } from '../lib/cart.ts';
import { SearchBox } from './SearchBox.tsx';
import { Notices } from './Notices.tsx';

/** Sets the browser tab's title for as long as the page is shown. */
export function useTitle(title: string | undefined) {
  const store = useStore()?.name;
  useEffect(() => {
    document.title = [title, store ?? 'Supermarket'].filter(Boolean).join(' | ');
  }, [title, store]);
}

const TABS = [
  { to: '/', label: 'Home', icon: House },
  { to: '/categories', label: 'Categories', icon: LayoutGrid },
  { to: '/products?offer=1&sort=DISCOUNT', label: 'Offers', icon: Tag },
  { to: '/cart', label: 'Cart', icon: ShoppingBasket },
  { to: '/account', label: 'Account', icon: User },
];

function useActiveTab(): string {
  const { pathname, search } = useLocation();
  if (pathname === '/') return 'Home';
  if (pathname.startsWith('/categor')) return 'Categories';
  if (pathname === '/products' && new URLSearchParams(search).get('offer') === '1') return 'Offers';
  if (pathname === '/cart' || pathname === '/checkout') return 'Cart';
  return pathname.startsWith('/account') || pathname === '/sign-in' ? 'Account' : '';
}

export function Layout() {
  const store = useStore();
  const user = useUser();
  const active = useActiveTab();
  const inCart = useCart()?.items.length ?? 0;
  return (
    <div className="flex min-h-dvh flex-col pb-16 md:pb-0">
      <a href="#content" className="sr-only z-50 rounded-lg bg-beet-fill px-4 py-3 text-white focus:not-sr-only focus:fixed focus:top-2 focus:left-2">
        Skip to content
      </a>
      <header className="sticky top-0 z-30 border-b border-line bg-page">
        <div className="shell flex flex-wrap items-center gap-x-8 gap-y-2 py-2.5 md:flex-nowrap md:py-3.5">
          <Link to="/" className="flex items-center gap-2 text-xl font-extrabold whitespace-nowrap text-beet [font-stretch:88%] md:text-2xl">
            <img src="/favicon.svg" alt="" width={30} height={30} />
            {store?.name ?? 'Supermarket'}
          </Link>
          <div className="order-last w-full md:order-none md:max-w-xl md:flex-1"><SearchBox /></div>
          <nav aria-label="Main" className="ml-auto hidden items-center gap-1 md:flex">
            {TABS.slice(1, 3).map((tab) => (
              <Link key={tab.label} to={tab.to} aria-current={active === tab.label ? 'page' : undefined}
                className="rounded-lg px-3 py-2 font-semibold hover:bg-raised aria-[current]:text-beet">{tab.label}</Link>
            ))}
            <Link to={user ? '/account' : '/sign-in'} className="flex items-center gap-2 rounded-lg px-3 py-2 font-semibold hover:bg-raised">
              <User size={20} aria-hidden />{user ? user.fullName?.split(' ')[0] || 'Account' : 'Sign in'}
            </Link>
            <Link to="/cart" aria-current={active === 'Cart' ? 'page' : undefined}
              className="ml-1 flex min-h-11 items-center gap-2 rounded-lg bg-beet-fill px-4 font-semibold text-white hover:bg-beet-fill-hover">
              <ShoppingBasket size={20} aria-hidden />Cart{inCart > 0 && <span className="tabular-nums">({inCart})</span>}
            </Link>
          </nav>
        </div>
      </header>

      <main id="content" tabIndex={-1} className="flex-1 outline-none"><Outlet /></main>

      {store && (
        <footer className="mt-20 border-t border-line">
          <div className="shell flex flex-col gap-x-10 gap-y-1 py-8 text-quiet md:flex-row">
            <p className="font-semibold text-ink">{store.name}</p>
            <p>{[store.addressLine1, store.addressLine2, store.city, store.pincode].filter(Boolean).join(', ')}</p>
            {store.phone && <a href={`tel:${store.phone}`} className="hover:text-ink">{phoneNumber(store.phone)}</a>}
            {store.fssaiNumber && <p>FSSAI {store.fssaiNumber}</p>}
          </div>
        </footer>
      )}

      <nav aria-label="Main" className="fixed inset-x-0 bottom-0 z-30 grid grid-cols-5 border-t border-line bg-page pb-[env(safe-area-inset-bottom)] md:hidden">
        {TABS.map(({ to, label, icon: Icon }) => (
          <NavLink key={label} to={to} aria-current={active === label ? 'page' : undefined}
            className={`flex h-15 flex-col items-center justify-center gap-0.5 text-[0.8125rem] font-medium ${active === label ? 'text-beet' : 'text-quiet'}`}>
            <span className="relative">
              <Icon size={23} aria-hidden strokeWidth={active === label ? 2.4 : 1.8} />
              {label === 'Cart' && inCart > 0 && (
                <span className="absolute -top-1 left-3.5 min-w-5 rounded-full bg-marigold px-1 text-center text-xs leading-5 font-bold text-on-marigold tabular-nums">
                  {inCart}<span className="sr-only"> products in</span>
                </span>
              )}
            </span>
            {label}
          </NavLink>
        ))}
      </nav>
      <Notices />
      <ScrollRestoration />
    </div>
  );
}
